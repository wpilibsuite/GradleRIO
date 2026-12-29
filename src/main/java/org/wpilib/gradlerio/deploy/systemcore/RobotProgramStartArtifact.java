package org.wpilib.gradlerio.deploy.systemcore;

import javax.inject.Inject;

import org.wpilib.deployutils.deploy.artifact.AbstractArtifact;
import org.wpilib.deployutils.deploy.context.DeployContext;
import org.wpilib.gradlerio.deploy.DeployStage;
import org.wpilib.gradlerio.deploy.StagedDeployTarget;
import org.wpilib.gradlerio.deploy.WPIRemoteTarget;

public class RobotProgramStartArtifact extends AbstractArtifact {

    @Inject
    public RobotProgramStartArtifact(String name, StagedDeployTarget target) {
        super(name, target);

        target.setDeployStage(this, DeployStage.ProgramStart);
    }

    private boolean isDebug() {
        if (getTarget() instanceof WPIRemoteTarget wpiTarget) {
            return wpiTarget.getDebug().get();
        }
        return false;
    }

    @Override
    public void deploy(DeployContext ctx) {
        ctx.execute("sudo systemctl enable robot 2> /dev/null");
        ctx.execute("sudo systemctl start " + (isDebug() ? "robot-debug" : "robot") + " 2> /dev/null");
        ctx.execute("sudo sync");
    }
}
