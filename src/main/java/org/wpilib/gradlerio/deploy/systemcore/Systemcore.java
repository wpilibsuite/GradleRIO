package org.wpilib.gradlerio.deploy.systemcore;

import java.util.regex.Pattern;

import javax.inject.Inject;

import org.gradle.api.Project;
import org.gradle.internal.os.OperatingSystem;
import org.wpilib.deployutils.deploy.DeployExtension;
import org.wpilib.deployutils.deploy.context.DeployContext;
import org.wpilib.deployutils.deploy.target.discovery.TargetVerificationException;
import org.wpilib.deployutils.deploy.target.location.SshDeployLocation;
import org.wpilib.gradlerio.deploy.WPILibExtension;
import org.wpilib.gradlerio.deploy.WPIRemoteTarget;
import org.wpilib.gradlerio.wpi.WPIExtension;
import org.wpilib.toolchain.NativePlatforms;

public class Systemcore extends WPIRemoteTarget {

    // WPILib 2027.1-2 and limelightosr-2027.1.0-beta-release share the same image version prefix.
    private static final Pattern WPILIB_VERSION = Pattern.compile("(\\d{4}\\.\\d+)-\\S+");
    private static final Pattern IMAGE_VERSION = Pattern.compile("(?:limelightosr-)?(\\d{4}\\.\\d+)(?:[.-]\\S+)?");

    private int team;
    private boolean checkImage = true;
    private String username = "systemcore";
    private String password = "systemcore";

    private final RobotProgramKillArtifact programKillArtifact;
    private final RobotProgramStartArtifact programStartArtifact;

    @Inject
    public Systemcore(String name, Project project, DeployExtension de, WPILibExtension firstExtension) {
        super(name, project, de, firstExtension);

        setDirectory("/home/systemcore");

        setMaxChannels(4);

        // Increase timeout. The only time this is really used is if the host is resolved,
        // but takes forever to connect, which can happen if the CPU is loaded.
        setTimeout(7);

        var wpilibVersion = project.getExtensions().getByType(WPIExtension.class).getWpilibVersion();
        setOnlyIf(ctx -> {
            if (checkImage && !isDry()) {
                verifyImageVersion(ctx, wpilibVersion.get());
            }
            return true;
        });

        programKillArtifact = project.getObjects().newInstance(RobotProgramKillArtifact.class, "programKill" + name, this);
        programStartArtifact = project.getObjects().newInstance(RobotProgramStartArtifact.class, "programStart" + name, this);

        getTargetPlatform().set(NativePlatforms.systemcore);

        getArtifacts().add(programKillArtifact);
        getArtifacts().add(programStartArtifact);
    }

    public RobotProgramKillArtifact getProgramKillArtifact() {
        return programKillArtifact;
    }

    public RobotProgramStartArtifact getProgramStartArtifact() {
        return programStartArtifact;
    }

    public boolean isCheckImage() {
        return checkImage;
    }

    public void setCheckImage(boolean checkImage) {
        this.checkImage = checkImage;
    }

    private static void verifyImageVersion(DeployContext ctx, String wpilibVersion) {
        var wpilib = WPILIB_VERSION.matcher(wpilibVersion);
        if (!wpilib.matches()) {
            throw new TargetVerificationException(
                    "Cannot determine the required Systemcore image for WPILib " + wpilibVersion);
        }
        String requiredVersion = wpilib.group(1);

        var result = ctx.execute("cat /etc/release.txt");
        if (result == null || result.getExitCode() != 0 || result.getResult() == null) {
            throw new TargetVerificationException("Could not read /etc/release.txt on the Systemcore.");
        }

        String release = result.getResult().trim();
        var image = IMAGE_VERSION.matcher(release);
        if (!image.matches()) {
            throw new TargetVerificationException(
                    "Could not parse the Systemcore image version '" + release + "' in /etc/release.txt.");
        }
        if (!image.group(1).equals(requiredVersion)) {
            throw new TargetVerificationException("Systemcore image is incompatible with WPILib " + wpilibVersion + "!"
                    + "\n    Installed image  " + release
                    + "\n    Required image   " + requiredVersion + ".x");
        }
    }

    void setUsername(String username) {
        this.username = username;
    }

    void setPassword(String password) {
        this.password = password;
    }

    public int getTeam() {
        return team;
    }

    public void useDefaultSystemcoreHostName() {
        this.addAddress("robot.local");
    }

    public void useCustomSystemcoreHostName(String hostName) {
        this.addAddress(hostName);
    }

    public void setTeam(int team) {
        this.team = team;
        OperatingSystem.current().isWindows();

        setAddresses(
            "10." + (team / 100) + "." + (team % 100) + ".2", // 10.TE.AM.2
            OperatingSystem.current().isWindows() ? "172.26.0.1" : "172.27.0.1", // Windows USB : Unix USB
            "172.30.0.1" // WiFi
        );
    }

    public void setAddresses(String... addresses) {
        this.getLocations().clear();

        for (String addr : addresses) {
            this.addAddress(addr);
        }

        getLocations().create("ds", FirstDsDeployLocation.class, ds -> {
            ds.setUser(username);
            ds.setPassword(password);
            ds.setIpv6(false);
        });

        getLocations().create("nids", NiDsDeployLocation.class, ds -> {
            ds.setUser(username);
            ds.setPassword(password);
            ds.setIpv6(false);
        });
    }

    public void addAddress(String address) {
        getLocations().create(address, SshDeployLocation.class, loc -> {
            loc.setAddress(address);
            loc.setIpv6(false);
            loc.setUser(username);
            loc.setPassword(password);
        });
    }

    @Override
    public String toString() {
        return "Systemcore[" + getName() + "]";
    }
}
