package jetbrains.buildServer.webhook;

import java.util.Collections;
import java.util.concurrent.atomic.AtomicReference;
import jetbrains.buildServer.BaseTestCase;
import jetbrains.buildServer.parameters.ParametersProvider;
import jetbrains.buildServer.serverSide.ProjectManager;
import jetbrains.buildServer.serverSide.SBuildServer;
import jetbrains.buildServer.serverSide.impl.ProjectEx;
import jetbrains.buildServer.util.HTTPRequestBuilder;
import jetbrains.buildServer.webhook.async.events.AsyncEvent;
import org.apache.http.util.EntityUtils;
import org.assertj.core.api.Assertions;
import org.jmock.Mock;
import org.jmock.core.Invocation;
import org.jmock.core.stub.CustomStub;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import static jetbrains.buildServer.webhook.WebhooksManager.EventNames.AGENT_REGISTRED;
import static jetbrains.buildServer.webhook.WebhooksManager.EventNames.BUILD_STARTED;

public class WebhooksEventListenerTest extends BaseTestCase {
    @DataProvider
    public Object[][] events() {
        return new Object[][]{
                {new AsyncEvent(BUILD_STARTED, 42L, "project")},
                {new AsyncEvent(AGENT_REGISTRED, 42L)}
        };
    }

    @Test(dataProvider = "events")
    public void passesConfiguredProjectToPayloadProducer(AsyncEvent event) {
        Mock project = configuredProject("project", event.getEventType());
        WebhookDataProducer producer = producerExpecting(project, event);

        Assertions.assertThat(deliver(event, project, producer)).isNotNull();
    }

    @Test(dataProvider = "events")
    public void deliversPayloadFromProducerImplementingOnlyOriginalContract(AsyncEvent event) throws Exception {
        Mock project = configuredProject("project", event.getEventType());
        AtomicReference<AsyncEvent> receivedEvent = new AtomicReference<>();
        AtomicReference<String> receivedFields = new AtomicReference<>();
        WebhookDataProducer producer = new WebhookDataProducer() {
            @Override
            public String getJson(AsyncEvent received, String fields) {
                receivedEvent.set(received);
                receivedFields.set(fields);
                return "{\"custom\":true}";
            }

            @Override
            public boolean support(AsyncEvent received) {
                return true;
            }
        };

        HTTPRequestBuilder.Request request = deliver(event, project, producer);

        Assertions.assertThat(receivedEvent.get()).isSameAs(event);
        Assertions.assertThat(receivedFields.get()).isEqualTo("fields=id");
        Assertions.assertThat(request).isNotNull();
        Assertions.assertThat(EntityUtils.toString(request.getEntityProducer().entity4())).isEqualTo("{\"custom\":true}");
    }

    @DataProvider
    public Object[][] urlOverrides() {
        return new Object[][]{{false}, {true}};
    }

    @Test(dataProvider = "urlOverrides")
    public void scopesPayloadToNearestProjectDefiningWebhookUrl(boolean childOverridesUrl) {
        AsyncEvent event = new AsyncEvent(BUILD_STARTED, 42L, "child");
        Mock owner = mock(ProjectEx.class, "owner");
        owner.stubs().method("getOwnParameters").will(returnValue(Collections.singletonMap(
                "teamcity.internal.webhooks.url", "https://webhook.invalid")));
        Mock intermediate = mock(ProjectEx.class, "intermediate");
        intermediate.stubs().method("getOwnParameters").will(returnValue(Collections.emptyMap()));
        intermediate.stubs().method("getParentProject").will(returnValue(owner.proxy()));
        Mock child = configuredProject("child", event.getEventType());
        child.stubs().method("getParentProject").will(returnValue(intermediate.proxy()));
        if (!childOverridesUrl) {
            child.stubs().method("getOwnParameters").will(returnValue(Collections.emptyMap()));
        }
        WebhookDataProducer producer = producerExpecting(childOverridesUrl ? child : owner, event);

        Assertions.assertThat(deliver(event, child, producer)).isNotNull();
    }

    @Test
    public void scopesServerWideWebhookUrlToRootProject() {
        AsyncEvent event = new AsyncEvent(BUILD_STARTED, 42L, "child");
        Mock root = mock(ProjectEx.class, "root");
        root.stubs().method("getOwnParameters").will(returnValue(Collections.emptyMap()));
        root.stubs().method("getParentProject").will(returnValue(null));
        Mock child = configuredProject("child", event.getEventType());
        child.stubs().method("getOwnParameters").will(returnValue(Collections.emptyMap()));
        child.stubs().method("getParentProject").will(returnValue(root.proxy()));
        WebhookDataProducer producer = producerExpecting(root, event);

        Assertions.assertThat(deliver(event, child, producer)).isNotNull();
    }

    private WebhookDataProducer producerExpecting(Mock project, AsyncEvent event) {
        Mock producer = mock(WebhookDataProducer.class);
        producer.stubs().method("support").with(same(event)).will(returnValue(true));
        producer.expects(once()).method("getJson").with(same(project.proxy()), same(event), eq("fields=id")).will(returnValue("{}"));
        return (WebhookDataProducer)producer.proxy();
    }

    private Mock configuredProject(String name, String eventType) {
        Mock project = mock(ProjectEx.class, name);
        project.stubs().method("getOwnParameters").will(returnValue(Collections.singletonMap(
                "teamcity.internal.webhooks.url", "https://webhook.invalid")));
        project.stubs().method("getBooleanInternalParameter").with(eq("teamcity.internal.webhooks.enable")).will(returnValue(true));
        project.stubs().method("getInternalParameterValue").with(eq("teamcity.internal.webhooks.events"), eq(""))
                .will(returnValue(eventType));
        project.stubs().method("getInternalParameterValue").with(eq("teamcity.internal.webhooks.url"), eq(""))
                .will(returnValue("https://webhook.invalid"));
        project.stubs().method("getInternalParameterValue").with(eq("teamcity.internal.webhooks." + eventType + ".fields"), eq(""))
                .will(returnValue("fields=id"));
        project.stubs().method("getInternalParameterValue").with(eq("teamcity.internal.webhooks.username"), eq(""))
                .will(returnValue(""));
        project.stubs().method("getInternalParameterValue").with(eq("teamcity.internal.webhooks.retry_count"), eq("0"))
                .will(returnValue("0"));
        Mock parameters = mock(ParametersProvider.class, name + "Parameters");
        parameters.stubs().method("get").with(eq("teamcity.internal.webhooks.password")).will(returnValue(null));
        project.stubs().method("getParametersProvider").will(returnValue(parameters.proxy()));
        return project;
    }

    private HTTPRequestBuilder.Request deliver(AsyncEvent event, Mock project, WebhookDataProducer producer) {
        Mock projectManager = mock(ProjectManager.class);
        if (event.getProjectId() == null) {
            projectManager.expects(once()).method("getRootProject").will(returnValue(project.proxy()));
        } else {
            projectManager.expects(once()).method("findProjectById").with(eq(event.getProjectId())).will(returnValue(project.proxy()));
        }
        Mock server = mock(SBuildServer.class);
        server.stubs().method("getProjectManager").will(returnValue(projectManager.proxy()));
        AtomicReference<HTTPRequestBuilder.Request> sentRequest = new AtomicReference<>();
        Mock handler = mock(HTTPRequestBuilder.RequestHandler.class);
        handler.expects(once()).method("doRequest").with(NOT_NULL).will(new CustomStub("capture webhook request") {
            @Override
            public Object invoke(Invocation invocation) {
                sentRequest.set((HTTPRequestBuilder.Request)invocation.parameterValues.get(0));
                return null;
            }
        });

        new WebhooksEventListener(producer, (SBuildServer)server.proxy(),
                () -> null, (HTTPRequestBuilder.RequestHandler)handler.proxy()).handle(event);
        return sentRequest.get();
    }
}
