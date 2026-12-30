package org.wpilib.gradlerio.deploy;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

import com.google.gson.GsonBuilder;

import org.codehaus.groovy.runtime.ResourceGroovyMethods;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;

public abstract class DebugFileTask extends DefaultTask {
    @Input
    public abstract MapProperty<String, String> getTargetFiles();

    @OutputFile
    public abstract RegularFileProperty getDebugFile();

    @Inject
    public DebugFileTask() {
        getOutputs().upToDateWhen(spec -> false);
    }

    @TaskAction
    public void execute() throws IOException {
        List<DebugInfo> debugInfo = new ArrayList<>();
        getTargetFiles().get().forEach((name, path) -> debugInfo.add(new DebugInfo(name, path)));
        GsonBuilder builder = new GsonBuilder();
        builder.setPrettyPrinting();
        File outputFile = getDebugFile().get().getAsFile();
        outputFile.getParentFile().mkdirs();
        ResourceGroovyMethods.setText(outputFile, builder.create().toJson(debugInfo), "UTF-8");
    }
}
