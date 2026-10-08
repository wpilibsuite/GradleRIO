package org.wpilib.gradlerio.deploy;

import java.io.File;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import org.wpilib.deployutils.deploy.artifact.PlannedFiles;

/**
 * Works out whether a planned deploy fits in the free storage on the target.
 *
 * Assumes every checked file is on the same partition as the target directory, so callers
 * should first limit the plan with {@link #under(PlannedFiles, String)}.
 *
 * This is kept separate from StorageCheckArtifact so it can be tested without a target.
 */
public final class StorageCheck {
    private StorageCheck() {
    }

    public static final class Result {
        private final long availableBytes;
        private final long requiredBytes;

        public Result(long availableBytes, long requiredBytes) {
            this.availableBytes = availableBytes;
            this.requiredBytes = requiredBytes;
        }

        public long getAvailableBytes() {
            return availableBytes;
        }

        /**
         * Gets the net bytes the deploy adds. Negative if the deploy frees space.
         *
         * @return Net required bytes.
         */
        public long getRequiredBytes() {
            return requiredBytes;
        }

        /**
         * A deploy that does not grow usage always fits, since overwritten files are
         * truncated before being rewritten.
         *
         * @param marginBytes Space that must remain free after the deploy.
         * @return True if the deploy fits.
         */
        public boolean fits(long marginBytes) {
            return requiredBytes <= 0 || requiredBytes + marginBytes <= availableBytes;
        }
    }

    static String quote(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    static String parentOf(String remotePath) {
        int idx = remotePath.lastIndexOf('/');
        return idx <= 0 ? "/" : remotePath.substring(0, idx);
    }

    private static boolean isUnder(String path, String root) {
        String prefix = root.endsWith("/") ? root : root + "/";
        return path.equals(root) || path.startsWith(prefix);
    }

    /**
     * Keeps only the planned files and cleaned directories under root.
     *
     * @param plan The planned files.
     * @param root The directory whose partition is checked.
     * @return The filtered plan.
     */
    public static PlannedFiles under(PlannedFiles plan, String root) {
        Map<String, File> files = new LinkedHashMap<>();
        for (Map.Entry<String, File> entry : plan.getFiles().entrySet()) {
            if (isUnder(entry.getKey(), root)) {
                files.put(entry.getKey(), entry.getValue());
            }
        }
        Set<String> cleanedDirs = new HashSet<>();
        for (String dir : plan.getCleanedDirectories()) {
            if (isUnder(dir, root)) {
                cleanedDirs.add(dir);
            }
        }
        return new PlannedFiles(files, cleanedDirs);
    }

    /**
     * Builds a shell script, run from the target directory, that prints one per line:
     * "A\t[available KiB]" for the partition holding the working directory, and
     * "F\t[size]\t[path]" for every existing file that may be overwritten or deleted.
     *
     * Everything goes to stdout, since the SSH session discards stderr.
     *
     * @param plan The planned files.
     * @return The script.
     */
    public static String buildQueryScript(PlannedFiles plan) {
        Set<String> fileDirs = new TreeSet<>();
        for (String remotePath : plan.getFiles().keySet()) {
            fileDirs.add(parentOf(remotePath));
        }

        StringBuilder script = new StringBuilder();
        script.append("df -Pk . | awk 'NR==2 {print \"A\\t\" $4}'\n");
        for (String dir : fileDirs) {
            script.append("find ").append(quote(dir))
                .append(" -maxdepth 1 -type f -printf 'F\\t%s\\t%p\\n' 2>/dev/null\n");
        }
        for (String dir : new TreeSet<>(plan.getCleanedDirectories())) {
            script.append("find ").append(quote(dir))
                .append(" -type f -printf 'F\\t%s\\t%p\\n' 2>/dev/null\n");
        }
        script.append("true\n");
        return script.toString();
    }

    /**
     * Computes the net storage the plan needs, from the output of
     * {@link #buildQueryScript(PlannedFiles)}.
     *
     * Each planned file costs its size minus the size of the file it overwrites. Files under a
     * cleaned directory that are not redeployed are deleted, so their size is credited back.
     * Sizes are not rounded to filesystem blocks; the caller's margin covers that overhead.
     *
     * @param plan The planned files.
     * @param output The script output.
     * @return The result, or empty if the free space could not be read.
     */
    public static Optional<Result> evaluate(PlannedFiles plan, String output) {
        if (output == null) {
            return Optional.empty();
        }

        Long availableBytes = null;
        Map<String, Long> remoteSizes = new HashMap<>();
        for (String line : output.split("\n")) {
            String[] parts = line.split("\t", 3);
            try {
                if (parts[0].equals("A") && parts.length == 2) {
                    availableBytes = Long.parseLong(parts[1].trim()) * 1024;
                } else if (parts[0].equals("F") && parts.length == 3) {
                    remoteSizes.put(parts[2], Long.parseLong(parts[1]));
                }
            } catch (NumberFormatException e) {
                // Skip malformed lines, such as file names containing newlines
            }
        }
        if (availableBytes == null) {
            return Optional.empty();
        }

        long required = 0;
        Set<String> counted = new HashSet<>();
        for (Map.Entry<String, File> entry : plan.getFiles().entrySet()) {
            required += entry.getValue().length();
            Long existing = remoteSizes.get(entry.getKey());
            if (existing != null) {
                required -= existing;
                counted.add(entry.getKey());
            }
        }
        for (String cleanedDir : plan.getCleanedDirectories()) {
            for (Map.Entry<String, Long> remote : remoteSizes.entrySet()) {
                if (isUnder(remote.getKey(), cleanedDir) && counted.add(remote.getKey())) {
                    required -= remote.getValue();
                }
            }
        }
        return Optional.of(new Result(availableBytes, required));
    }

    public static String formatBytes(long bytes) {
        return String.format("%.1f MB", bytes / (1024.0 * 1024.0));
    }
}
