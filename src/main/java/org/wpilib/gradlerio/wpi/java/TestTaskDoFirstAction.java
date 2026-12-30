package org.wpilib.gradlerio.wpi.java;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

import org.gradle.api.Action;
import org.gradle.api.Task;
import org.gradle.api.file.Directory;
import org.gradle.api.provider.Provider;
import org.gradle.internal.os.OperatingSystem;
import org.gradle.process.JavaForkOptions;

public class TestTaskDoFirstAction implements Action<Task> {

    private final Provider<Directory> extract;

    public TestTaskDoFirstAction(Provider<Directory> extract) {
        this.extract = extract;
    }

    @Override
    public void execute(Task task) {
        JavaForkOptions t = (JavaForkOptions) task;
        Map<String, String> env = new HashMap<>();

        String ldpath = extract.get().getAsFile().getAbsolutePath();

        if (OperatingSystem.current().isUnix()) {
            env.put("LD_LIBRARY_PATH", ldpath);
            env.put("DYLD_FALLBACK_LIBRARY_PATH", ldpath);
            env.put("DYLD_LIBRARY_PATH", ldpath);
        } else if (OperatingSystem.current().isWindows()) {
            env.put("PATH", System.getenv("PATH") + File.pathSeparator + ldpath);
        }

        t.environment(env);

        String jlp = ldpath;

        if (t.getSystemProperties().containsKey("java.library.path")) {
            jlp = (String) t.getSystemProperties().get("java.library.path") + File.pathSeparator + ldpath;
        }
        t.getSystemProperties().put("java.library.path", jlp);

    }

}
