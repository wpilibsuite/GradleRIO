package org.wpilib.gradlerio.deploy;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

import javax.inject.Inject;

import org.gradle.api.GradleException;
import org.wpilib.deployutils.deploy.CommandDeployResult;
import org.wpilib.deployutils.deploy.artifact.AbstractArtifact;
import org.wpilib.deployutils.deploy.artifact.Artifact;
import org.wpilib.deployutils.deploy.artifact.JavaClasspathArtifact;
import org.wpilib.deployutils.deploy.artifact.NativeExecutableArtifact;
import org.wpilib.deployutils.deploy.artifact.PlannedFiles;
import org.wpilib.deployutils.deploy.context.DeployContext;
import org.wpilib.deployutils.deploy.target.RemoteTarget;
import org.wpilib.deployutils.log.ETLogger;

/**
 * Fails the deploy before the robot program is stopped if the files about to be deployed
 * will not fit in the free storage on the target.
 *
 * If free space cannot be determined, including on dry runs, the check logs a warning and lets
 * the deploy continue.
 */
public class StorageCheckArtifact extends AbstractArtifact {
    /**
     * Space that must remain free after the deploy. It also covers filesystem block overhead
     * and small files not counted by the check.
     */
    public static final long MARGIN_BYTES = 16L * 1024 * 1024;

    @Inject
    public StorageCheckArtifact(String name, StagedDeployTarget target) {
        super(name, target);

        target.setDeployStage(this, DeployStage.BeforeProgramKill);

        // Measuring local files requires them to be built. Nothing else forces the builds to
        // finish before BeforeProgramKill, so depend on them explicitly. Only the robot program's
        // Java and native outputs are built; static files and JNI libraries come from the source
        // tree and downloads. A file that has not been built is measured as 0 bytes.
        Callable<List<Object>> buildInputs = this::computeBuildInputs;
        dependsOn(buildInputs);
    }

    private List<Object> computeBuildInputs() {
        List<Object> inputs = new ArrayList<>();
        for (Artifact artifact : getTarget().getArtifacts()) {
            if (artifact == this || artifact.isDisabled()) {
                continue;
            }
            if (artifact instanceof JavaClasspathArtifact) {
                JavaClasspathArtifact java = (JavaClasspathArtifact) artifact;
                addIfPresent(inputs, java.getJarProvider().getOrNull());
                addIfPresent(inputs, java.getConfigurationProvider().getOrNull());
            }
            if (artifact instanceof NativeExecutableArtifact) {
                NativeExecutableArtifact nativeArtifact = (NativeExecutableArtifact) artifact;
                if (nativeArtifact.getBinary().isPresent()) {
                    inputs.add(nativeArtifact.getInstallTaskProvider());
                }
            }
        }
        return inputs;
    }

    private static void addIfPresent(List<Object> inputs, Object input) {
        if (input != null) {
            inputs.add(input);
        }
    }

    private void log(DeployContext ctx, String message) {
        ETLogger logger = ctx.getLogger();
        if (logger != null) {
            logger.log(message);
        }
    }

    private String executeSilently(DeployContext ctx, String command) {
        ETLogger logger = ctx.getLogger();
        if (logger != null) {
            logger.silent(true);
        }
        try {
            CommandDeployResult result = ctx.execute(command);
            return result == null ? null : result.getResult();
        } finally {
            if (logger != null) {
                logger.silent(false);
            }
        }
    }

    @Override
    public void deploy(DeployContext ctx) {
        RemoteTarget target = getTarget();

        // onlyIf predicates are not evaluated, since some depend on state that is only set
        // when their artifact deploys. Counting a skipped artifact only makes the check stricter.
        PlannedFiles plan = PlannedFiles.EMPTY;
        for (Artifact artifact : target.getArtifacts()) {
            if (artifact == this || artifact.isDisabled()) {
                continue;
            }
            plan = plan.plus(artifact.getPlannedFiles());
        }

        // Everything GradleRIO deploys shares the target directory's partition. Files deployed
        // elsewhere are not checked, rather than being counted against the wrong partition.
        String root = ctx.getWorkingDir();
        plan = StorageCheck.under(plan, root);
        if (plan.getFiles().isEmpty()) {
            return;
        }

        String output = executeSilently(ctx, StorageCheck.buildQueryScript(plan));
        Optional<StorageCheck.Result> result = StorageCheck.evaluate(plan, output);
        if (result.isEmpty()) {
            log(ctx, "WARNING: Storage check skipped, could not read free space on " + target);
            return;
        }

        long required = result.get().getRequiredBytes();
        long available = result.get().getAvailableBytes();
        log(ctx, "Storage in " + root + ": deploy needs " + StorageCheck.formatBytes(required) + ", "
                + StorageCheck.formatBytes(available) + " available");

        if (result.get().fits(MARGIN_BYTES)) {
            return;
        }

        StringBuilder message = new StringBuilder();
        message.append("Not enough storage on ").append(target).append(" to deploy: needs ")
                .append(StorageCheck.formatBytes(required))
                .append(" (plus ").append(StorageCheck.formatBytes(MARGIN_BYTES)).append(" margin) in ").append(root)
                .append(" but only ").append(StorageCheck.formatBytes(available)).append(" is available.\n");
        message.append("The robot program was NOT stopped.\n");

        String largest = executeSilently(ctx, "du -xsh ./* 2>/dev/null | sort -rh | head -n 5");
        if (largest != null && !largest.isBlank()) {
            message.append("Largest items in ").append(root).append(":\n");
            for (String line : largest.strip().split("\n")) {
                message.append("  ").append(line.strip()).append('\n');
            }
        }
        message.append("Free up space on the robot, or rerun with -PskipStorageCheck to bypass this check.");
        throw new GradleException(message.toString());
    }
}
