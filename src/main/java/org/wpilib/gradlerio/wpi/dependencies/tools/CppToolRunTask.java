package org.wpilib.gradlerio.wpi.dependencies.tools;

import java.io.File;
import java.io.IOException;

import javax.inject.Inject;

import org.codehaus.groovy.runtime.IOGroovyMethods;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.Directory;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.ProjectLayout;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.internal.os.OperatingSystem;
import org.gradle.process.ExecOperations;
import org.wpilib.gradlerio.SingletonTask;

public class CppToolRunTask extends DefaultTask implements SingletonTask {
    private final Property<String> toolName;
    private final DirectoryProperty toolsFolder;
    private final ExecOperations operations;
    private final Directory projectDirectory;

    @Internal
    public Property<String> getToolName() {
        return toolName;
    }

    @Internal
    public DirectoryProperty getToolsFolder() {
        return toolsFolder;
    }

    @Inject
    public CppToolRunTask(ObjectFactory objects, ExecOperations execOperations, ProjectLayout layout) {
        setGroup("GradleRIO");

        this.toolName = objects.property(String.class);
        toolsFolder = objects.directoryProperty();
        operations = execOperations;
        projectDirectory = layout.getProjectDirectory();
    }

    @TaskAction
    public void runTool() {
        boolean isWindows = OperatingSystem.current().isWindows();
        boolean isMac = OperatingSystem.current().isMacOsX();
        if (isWindows) {
            runToolWindows();
        } else if (isMac) {
            runToolMac();
        } else {
            runToolUnix();
        }
    }

    private String getArgumentPath(String toolNameLower) {
        return projectDirectory.file("." + toolNameLower).getAsFile().getAbsolutePath();
    }

    private void runToolWindows() {
        Directory toolsFolder = this.toolsFolder.get();
        String toolName = this.toolName.get();
        File outputFile = toolsFolder.file(toolName + ".exe").getAsFile();
        ProcessBuilder builder = new ProcessBuilder(outputFile.getAbsolutePath(),
                getArgumentPath(toolName.toLowerCase()));
        try {
            Process proc = builder.start();
            int result = proc.waitFor();
            if (result != 0) {
                String stdOut = IOGroovyMethods.getText(proc.getInputStream());
                String stdErr = IOGroovyMethods.getText(proc.getErrorStream());
                throw new ToolRunException(stdOut, stdErr);
            }
        } catch (IOException | InterruptedException e) {
            throw new RuntimeException(e);
        }

    }

    private void runToolUnix() {
        Directory toolsFolder = this.toolsFolder.get();
        String toolName = this.toolName.get();
        File outputFile = toolsFolder.file(toolName).getAsFile();
        operations.exec(spec -> {
            spec.setExecutable(outputFile.getAbsolutePath());
            spec.args(getArgumentPath(toolName.toLowerCase()));
        });
    }

    private void runToolMac() {
        Directory toolsFolder = this.toolsFolder.get();
        String toolName = this.toolName.get();
        String toolApp = toolName + ".app";
        File outputFile = toolsFolder.file(toolApp).getAsFile();
        String argPath = getArgumentPath(toolName.toLowerCase());
        operations.exec(spec -> {
            spec.setExecutable("open");
            spec.args(outputFile.getAbsolutePath(), "--args", argPath);
        });
    }

    @Override
    @Internal
    public Provider<String> getSingletonName() {
        return toolName;
    }
}
