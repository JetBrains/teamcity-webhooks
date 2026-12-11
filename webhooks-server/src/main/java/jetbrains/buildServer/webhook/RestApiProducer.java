package jetbrains.buildServer.webhook;

import jetbrains.buildServer.serverSide.ProjectManager;
import jetbrains.buildServer.serverSide.SProject;
import jetbrains.buildServer.serverSide.TeamCityProperties;
import jetbrains.buildServer.serverSide.auth.Role;
import jetbrains.buildServer.serverSide.auth.RolesManager;
import jetbrains.buildServer.users.SUser;
import jetbrains.buildServer.web.impl.RestApiFacade;
import jetbrains.buildServer.webhook.async.events.AsyncEvent;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

import static java.lang.String.format;
import static java.util.Collections.emptyMap;
import static jetbrains.buildServer.webhook.WebhooksManager.EventNames.*;
import static jetbrains.buildServer.webhook.WebhooksManager.EventNames.BUILD_INTERRUPTED;

/**
 * {@link WebhookDataProducer} uses TeamCity rest-api for building webhooks payload
 */
@Component
public class RestApiProducer implements WebhookDataProducer {

    private enum EventType {
        AGENT(Arrays.asList(AGENT_REGISTRED, AGENT_UNREGISTERED, AGENT_REMOVED), "/app/rest/agents/id:"),
        BUILD(Arrays.asList(BUILD_STARTED, BUILD_FINISHED, BUILD_INTERRUPTED, CHANGES_LOADED, BUILD_TYPE_ADDED_TO_QUEUE, BUILD_REMOVED_FROM_QUEUE, BUILD_PROBLEMS_CHANGED), "/app/rest/builds/promotionId:");

        private String restApiUrl;
        private List<String> events;

        EventType(List<String> events, String restApiUrl) {
            this.events = events;
            this.restApiUrl = restApiUrl;
        }

        static EventType getEventType(String event) {
            for(EventType type : EventType.values()) {
                if (type.events.contains(event))
                    return type;
            }
            throw new IllegalArgumentException(format("Event %s is not supported.", event));
        }

        String getRestApiUrl() {
            return restApiUrl;
        }
    }

    private final RestApiFacade restApiFacade;
    private final RolesManager rolesManager;
    private final ProjectManager projectManager;

    public RestApiProducer(RestApiFacade restApiFacade, RolesManager rolesManager, ProjectManager projectManager) {
        this.restApiFacade = restApiFacade;
        this.rolesManager = rolesManager;
        this.projectManager = projectManager;
    }

    @Deprecated
    @Override
    public String getJson(AsyncEvent event, String fields) {
        return getJson(null, event, fields);
    }

    @Override
    public String getJson(SProject project, AsyncEvent event, String fields) {
        EventType eventType = EventType.getEventType(event.getEventType());
        String objectRestUrl = eventType.getRestApiUrl() + event.getObjectId();
        try {
            String payload;
            if (TeamCityProperties.getBoolean("teamcity.internal.webhooks.useSuperUser")) {
                payload = restApiFacade.getJson(objectRestUrl, fields);
            } else {
                Role projectAdmin = rolesManager.findRoleById("PROJECT_ADMIN");
                if (projectAdmin == null) {
                    throw new IllegalStateException("Cannot generate webhook payload: PROJECT_ADMIN role is missing");
                }
                SProject webhookProject = project != null ? project : WebhookProjectResolver.getConfigurationProject(
                        WebhookProjectResolver.getEventProject(projectManager, event));
                SUser user = new WebhookUser(webhookProject, projectAdmin, eventType == EventType.AGENT);
                payload = restApiFacade.getJson(user, objectRestUrl, fields, emptyMap());
            }
            return format("{ \"eventType\" : \"%s\", \"payload\" : %s }", event.getEventType(), payload);
        } catch (RestApiFacade.InternalRestApiCallException e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public boolean support(AsyncEvent event) {
        try {
            EventType.getEventType(event.getEventType());
        } catch (IllegalArgumentException e) {
            return false;
        }
        return true;
    }
}
