package jetbrains.buildServer.webhook;

import jetbrains.buildServer.serverSide.ProjectManager;
import jetbrains.buildServer.serverSide.SProject;
import jetbrains.buildServer.webhook.async.events.AsyncEvent;

final class WebhookProjectResolver {
    static final String WEBHOOK_URL_PARAMETER = "teamcity.internal.webhooks.url";

    private WebhookProjectResolver() {
    }

    static SProject getEventProject(ProjectManager projectManager, AsyncEvent event) {
        return event.getProjectId() == null
                ? projectManager.getRootProject()
                : projectManager.findProjectById(event.getProjectId());
    }

    static SProject getConfigurationProject(SProject project) {
        while (!project.getOwnParameters().containsKey(WEBHOOK_URL_PARAMETER)) {
            SProject parent = project.getParentProject();
            if (parent == null) {
                // A server-wide webhook URL belongs to the root project's scope.
                return project;
            }
            project = parent;
        }
        return project;
    }
}
