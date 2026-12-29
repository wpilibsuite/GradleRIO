package org.wpilib.gradlerio.deploy;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import javax.inject.Inject;

import com.google.gson.GsonBuilder;

import org.codehaus.groovy.runtime.ResourceGroovyMethods;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;

import org.wpilib.deployutils.deploy.target.RemoteTarget;

public class TargetDebugFileTask extends DefaultTask {

    private transient RemoteTarget target;
    private Provider<List<DebuggableArtifact>> artifacts;

    @Internal
    public RemoteTarget getTarget() {
        return target;
    }

    public void setTarget(RemoteTarget target) {
        this.target = target;
        artifacts = getProject().provider(() -> List.copyOf(target.getArtifacts().withType(DebuggableArtifact.class)));
    }

    private final RegularFileProperty debugFile;

    @OutputFile
    public RegularFileProperty getDebugFile() {
        return debugFile;
    }

    @Inject
    public TargetDebugFileTask(ObjectFactory objects) {
        getOutputs().upToDateWhen((spec) -> false);
        Callable<Object[]> cbl = () -> target.getArtifacts().withType(DebuggableArtifact.class).stream().map(x -> x.getDeployTask()).toArray();
        dependsOn(cbl);
        debugFile = objects.fileProperty();
    }

    @TaskAction
    public void execute() throws IOException {
        List<TargetDebugInfo> debugList = new ArrayList<>();
        for (DebuggableArtifact artifact : artifacts.get()) {
            debugList.add(artifact.getTargetDebugInfo());
        }
        GsonBuilder builder = new GsonBuilder();
        builder.setPrettyPrinting();
        File outputFile = debugFile.get().getAsFile();
        outputFile.getParentFile().mkdirs();
        ResourceGroovyMethods.setText(outputFile, builder.create().toJson(debugList), "UTF-8");
    }
}
