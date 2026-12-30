package org.wpilib.gradlerio.deploy.systemcore;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

import javax.inject.Inject;

import org.wpilib.deployutils.PathUtils;
import org.wpilib.deployutils.deploy.artifact.CommandArtifact;
import org.wpilib.deployutils.deploy.context.DeployContext;
import org.wpilib.gradlerio.deploy.DeployStage;
import org.wpilib.gradlerio.deploy.StagedDeployTarget;
import org.wpilib.gradlerio.deploy.WPIRemoteTarget;

public class RobotCommandArtifact extends CommandArtifact {

    public static final String ROBOT_COMMAND_FILE = "robotCommand";
    public static final String ARG_FILE = "robotCommand.args";
    public static final String ROBOT_DEBUG_COMMAND_FILE = "robotDebugCommand";
    public static final String DEBUG_ARG_FILE = "robotDebugCommand.args";

    private Function<DeployContext, String> robotCommandFunc;
    private Function<DeployContext, String> argFileFunc;
    private Function<DeployContext, String> robotDebugCommandFunc;
    private Function<DeployContext, String> debugArgFileFunc;

    @Inject
    public RobotCommandArtifact(String name, StagedDeployTarget target) {
        super(name, target);

        target.setDeployStage(this, DeployStage.FileDeploy);
    }

    public Function<DeployContext, String> getRobotCommandFunc() {
        return robotCommandFunc;
    }

    public void setRobotCommandFunc(Function<DeployContext, String> robotCommandFunc) {
        this.robotCommandFunc = robotCommandFunc;
    }

    public Function<DeployContext, String> getArgFileFunc() {
        return argFileFunc;
    }

    public void setArgFileFunc(Function<DeployContext, String> argFileFunc) {
        this.argFileFunc = argFileFunc;
    }

    public Function<DeployContext, String> getRobotDebugCommandFunc() {
        return robotDebugCommandFunc;
    }

    public void setRobotDebugCommandFunc(Function<DeployContext, String> robotDebugCommandFunc) {
        this.robotDebugCommandFunc = robotDebugCommandFunc;
    }

    public Function<DeployContext, String> getDebugArgFileFunc() {
        return debugArgFileFunc;
    }

    public void setDebugArgFileFunc(Function<DeployContext, String> debugArgFileFunc) {
        this.debugArgFileFunc = debugArgFileFunc;
    }

    private boolean isDebug() {
        if (getTarget() instanceof WPIRemoteTarget wpiTarget) {
            return wpiTarget.getDebug().get();
        }
        return false;
    }

    @Override
    public void deploy(DeployContext ctx) {
        var robotCommandPath = PathUtils.combine(ctx.getWorkingDir(), ROBOT_COMMAND_FILE);
        var argsPath = PathUtils.combine(ctx.getWorkingDir(), ARG_FILE);
        var robotDebugCommandPath = PathUtils.combine(ctx.getWorkingDir(), ROBOT_DEBUG_COMMAND_FILE);
        var debugArgsPath = PathUtils.combine(ctx.getWorkingDir(), DEBUG_ARG_FILE);

        boolean writeDebug = isDebug() && robotDebugCommandFunc != null;

        Map<String, String> files = new HashMap<>();
        files.put(robotCommandPath, robotCommandFunc.apply(ctx));
        if (argFileFunc != null) {
            files.put(argsPath, argFileFunc.apply(ctx));
        }
        if (writeDebug) {
            files.put(robotDebugCommandPath, robotDebugCommandFunc.apply(ctx));
            if (debugArgFileFunc != null) {
                files.put(debugArgsPath, debugArgFileFunc.apply(ctx));
            }
        }

        ctx.putStringFiles(files);

        for (String path : files.keySet()) {
            ctx.execute("chmod +x " + path + "; chown systemcore " + path);
        }

        if (!writeDebug) {
            ctx.execute("rm -f " + robotDebugCommandPath + " " + debugArgsPath);
        }
    }
}
