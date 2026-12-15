package org.wpilib.gradlerio.deploy;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;

import javax.inject.Inject;

import org.gradle.api.Action;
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

    private PlannedFiles fullPlan = PlannedFiles.EMPTY;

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

        // Planning resolves configurations, which must happen on the task thread rather than in
        // deploy(), which runs on a worker. Other artifacts set their files in their own
        // pre-worker actions, which have not run yet, so run them first. Those actions only set
        // properties, so running them again when their artifact deploys is harmless.
        getPreWorkerThread().add(self -> {
            if (isDisabled()) {
                return;
            }
            for (Artifact artifact : otherArtifacts()) {
                for (Action<Artifact> action : artifact.getPreWorkerThread()) {
                    action.execute(artifact);
                }
                fullPlan = fullPlan.plus(artifact.getPlannedFiles());
            }
        });
    }

    // onlyIf predicates are not evaluated, since some depend on state that is only set when
    // their artifact deploys. Counting a skipped artifact only makes the check stricter.
    private List<Artifact> otherArtifacts() {
        return getTarget().getArtifacts().stream()
                .filter(artifact -> artifact != this && !artifact.isDisabled())
                .toList();
    }

    private List<Object> computeBuildInputs() {
        List<Object> inputs = new ArrayList<>();
        for (Artifact artifact : otherArtifacts()) {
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

    private String executeSilently(DeployContext ctx, String command) {
        ETLogger logger = ctx.getLogger();
        logger.silent(true);
        try {
            CommandDeployResult result = ctx.execute(command);
            return result == null ? null : result.getResult();
        } finally {
            logger.silent(false);
        }
    }

    @Override
    public void deploy(DeployContext ctx) {
        RemoteTarget target = getTarget();

        String root = ctx.getWorkingDir();
        if (fullPlan.getFiles().isEmpty()) {
            return;
        }

        String output = executeSilently(ctx, StorageCheck.buildQueryScript(fullPlan));
        Optional<StorageCheck.Result> result = StorageCheck.evaluate(fullPlan, output);
        if (result.isEmpty()) {
            ctx.getLogger().log("WARNING: Storage check skipped, could not read free space on " + target);
            return;
        }

        long required = result.get().requiredBytes();
        long available = result.get().availableBytes();
        ctx.getLogger().log("Storage in " + root + ": deploy needs " + StorageCheck.formatBytes(required) + ", "
                + StorageCheck.formatBytes(available) + " available");

        if (result.get().fits(MARGIN_BYTES)) {
            return;
        }

        StringBuilder message = new StringBuilder(String.format(
                "Not enough storage on %s to deploy: needs %s (plus %s margin) in %s but only %s is available.\n"
                        + "The robot program was NOT stopped.\n",
                target, StorageCheck.formatBytes(required), StorageCheck.formatBytes(MARGIN_BYTES), root,
                StorageCheck.formatBytes(available)));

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
