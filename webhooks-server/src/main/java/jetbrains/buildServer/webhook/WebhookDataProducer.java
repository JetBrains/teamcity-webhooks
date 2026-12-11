package jetbrains.buildServer.webhook;

import jetbrains.buildServer.serverSide.SProject;
import jetbrains.buildServer.webhook.async.events.AsyncEvent;

/**
 * Implementation of this interface and mark it as {@link org.springframework.context.annotation.Primary}
 * allows to override webhooks data format and use custom one instead of {@link RestApiProducer}
 */
public interface WebhookDataProducer {

    /**
     * Generates a custom payload without project context.
     * @deprecated Implement the overload accepting a project when payload generation needs permission checks.
     */
    @Deprecated
    String getJson(AsyncEvent event, String fields);

    /**
     * Generates the event payload within the webhook project's permissions.
     * @param project nearest project defining the webhook URL; the root project for a server-wide URL or agent events
     * @param event event triggered webhook sending
     * @param fields list of required fields in webhook
     */
    default String getJson(SProject project, AsyncEvent event, String fields) {
        return getJson(event, fields);
    }

    /**
     * @return true if webhook payload can be generate for {@param event},
     *  or false if the payload cannot be generated
     */
    boolean support(AsyncEvent event);
}
