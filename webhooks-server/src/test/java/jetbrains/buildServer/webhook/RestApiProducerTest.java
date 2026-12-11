package jetbrains.buildServer.webhook;

import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import javax.servlet.ServletContext;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import jetbrains.buildServer.BaseTestCase;
import jetbrains.buildServer.controllers.BaseController;
import jetbrains.buildServer.controllers.fakes.FakeHttpRequestsFactory;
import jetbrains.buildServer.serverSide.ProjectManager;
import jetbrains.buildServer.serverSide.SProject;
import jetbrains.buildServer.serverSide.SecurityContextEx;
import jetbrains.buildServer.serverSide.ServerResponsibility;
import jetbrains.buildServer.serverSide.auth.AuthorityHolder;
import jetbrains.buildServer.serverSide.auth.Permission;
import jetbrains.buildServer.serverSide.auth.Permissions;
import jetbrains.buildServer.serverSide.auth.Role;
import jetbrains.buildServer.serverSide.auth.RoleScope;
import jetbrains.buildServer.serverSide.auth.RolesManager;
import jetbrains.buildServer.serverSide.impl.auth.SecurityContextImpl;
import jetbrains.buildServer.users.SUser;
import jetbrains.buildServer.users.UserModelEx;
import jetbrains.buildServer.web.impl.RestApiFacade;
import jetbrains.buildServer.web.util.SessionUser;
import jetbrains.buildServer.webhook.async.events.AsyncEvent;
import jetbrains.spring.web.UrlMapping;
import org.assertj.core.api.Assertions;
import org.jmock.Mock;
import org.springframework.web.servlet.ModelAndView;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

import static jetbrains.buildServer.webhook.WebhooksManager.EventNames.*;

public class RestApiProducerTest extends BaseTestCase {
    private Mock rolesManager;
    private Mock projectAdmin;
    private Mock projectManager;
    private RestApiProducer producer;
    private SUser requestUser;
    private String requestPath;
    private String requestQuery;
    private boolean superUserRequest;

    @BeforeMethod(alwaysRun = true)
    public void setUpWebhook() {
        requestUser = null;
        requestPath = null;
        requestQuery = null;
        superUserRequest = false;
        rolesManager = mock(RolesManager.class);
        projectAdmin = mock(Role.class);
        projectManager = mock(ProjectManager.class);
        rolesManager.stubs().method("findRoleById").with(eq("PROJECT_ADMIN")).will(returnValue(projectAdmin.proxy()));
        projectAdmin.stubs().method("getPermissions").will(returnValue(new Permissions(
                Permission.VIEW_PROJECT, Permission.VIEW_BUILD_CONFIGURATION_SETTINGS,
                Permission.VIEW_AGENT_DETAILS_FOR_PROJECT, Permission.EDIT_PROJECT, Permission.RUN_BUILD,
                Permission.VIEW_ALL_USERS, Permission.VIEW_AGENT_DETAILS, Permission.CHANGE_SERVER_SETTINGS)));
        RestApiFacade facade = new RestApiFacade(new UrlMapping(),
                new FakeHttpRequestsFactory((ServletContext)mock(ServletContext.class).proxy()),
                (UserModelEx)mock(UserModelEx.class).proxy(), (SecurityContextEx)mock(SecurityContextEx.class).proxy()) {
            @Override
            public String getJson(String path, String query) {
                superUserRequest = true;
                requestPath = path;
                requestQuery = query;
                return "{\"id\":42}";
            }

            @Override
            public String getJson(SUser user, String path, String query, Map<String, Object> requestAttrs) {
                requestUser = user;
                requestPath = path;
                requestQuery = query;
                Assertions.assertThat(requestAttrs).isEmpty();
                return "{\"id\":42}";
            }
        };
        producer = new RestApiProducer(facade, (RolesManager)rolesManager.proxy(), (ProjectManager)projectManager.proxy());
    }

    @Test
    public void usesProjectScopedUser() {
        SProject grandchild = project("grandchild");
        SProject child = project("child", grandchild);
        SProject project = project("project", child, grandchild);

        String result = producer.getJson(project, new AsyncEvent(BUILD_STARTED, 42L, "project"), "fields=id,buildType");

        Assertions.assertThat(result).isEqualTo("{ \"eventType\" : \"BUILD_STARTED\", \"payload\" : {\"id\":42} }");
        Assertions.assertThat(requestPath).isEqualTo("/app/rest/builds/promotionId:42");
        Assertions.assertThat(requestQuery).isEqualTo("fields=id,buildType");
        Assertions.assertThat(superUserRequest).isFalse();
        Assertions.assertThat(requestUser.getUsername()).isEqualTo("system webhook user");
        Assertions.assertThat(requestUser.getProjectsPermissions()).containsOnlyKeys("project", "child", "grandchild");
        for (String id : Arrays.asList("project", "child", "grandchild")) {
            Assertions.assertThat(requestUser.getPermissionsGrantedForProject(id).toList()).containsExactlyInAnyOrder(
                    Permission.VIEW_PROJECT, Permission.VIEW_BUILD_CONFIGURATION_SETTINGS, Permission.VIEW_AGENT_DETAILS_FOR_PROJECT);
        }
        for (String id : Arrays.asList("_Root", "parent", "sibling")) {
            Assertions.assertThat(requestUser.getPermissionsGrantedForProject(id).isEmpty()).as(id).isTrue();
        }
        Assertions.assertThat(requestUser.getGlobalPermissions().isEmpty()).isTrue();
        Assertions.assertThat(requestUser.isSystemAdministratorRoleGranted()).isFalse();
    }

    @Test
    public void usesCurrentRolePermissionsForEachPayload() {
        SProject project = project("project");
        AsyncEvent event = new AsyncEvent(BUILD_STARTED, 42L, "project");
        producer.getJson(project, event, "");
        Assertions.assertThat(requestUser.isPermissionGrantedForProject("project", Permission.VIEW_BUILD_CONFIGURATION_SETTINGS)).isTrue();

        projectAdmin.stubs().method("getPermissions").will(returnValue(new Permissions(Permission.VIEW_PROJECT)));
        producer.getJson(project, event, "");

        Assertions.assertThat(requestUser.getPermissionsGrantedForProject("project").toList()).containsExactly(Permission.VIEW_PROJECT);
    }

    @DataProvider
    public Object[][] agentEvents() {
        return new Object[][]{{AGENT_REGISTRED}, {AGENT_UNREGISTERED}, {AGENT_REMOVED}};
    }

    @Test(dataProvider = "agentEvents")
    public void agentEventsHaveGlobalAgentReadPermission(String eventType) {
        producer.getJson(project("_Root", project("project")), new AsyncEvent(eventType, 42L), "fields=id,name");

        Assertions.assertThat(requestPath).isEqualTo("/app/rest/agents/id:42");
        Assertions.assertThat(requestUser.getGlobalPermissions().toList()).containsExactly(Permission.VIEW_AGENT_DETAILS);
        Assertions.assertThat(requestUser.isPermissionGrantedForProject("project", Permission.VIEW_PROJECT)).isTrue();
        assertReadOnly(requestUser);
    }

    @Test
    public void buildEventsInRootDoNotHaveGlobalAgentPermission() {
        producer.getJson(project("_Root"), new AsyncEvent(BUILD_STARTED, 42L, "_Root"), "");

        Assertions.assertThat(requestUser.getGlobalPermissions().isEmpty()).isTrue();
    }

    @Test
    public void agentEventsOutsideRootDoNotHaveGlobalAgentPermission() {
        producer.getJson(project("project"), new AsyncEvent(AGENT_REGISTRED, 42L, "project"), "");

        Assertions.assertThat(requestUser.getGlobalPermissions().isEmpty()).isTrue();
    }

    @Test
    public void missingProjectAdminRoleDoesNotFallBackToSuperuser() {
        rolesManager.stubs().method("findRoleById").with(eq("PROJECT_ADMIN")).will(returnValue(null));
        SProject project = project("project");

        Assertions.assertThatThrownBy(() -> producer.getJson(project, new AsyncEvent(BUILD_STARTED, 42L, "project"), ""))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("PROJECT_ADMIN");
        Assertions.assertThat(requestUser).isNull();
    }

    @DataProvider
    public Object[][] legacyEvents() {
        return new Object[][]{
                {BUILD_STARTED, "/app/rest/builds/promotionId:42"},
                {AGENT_REGISTRED, "/app/rest/agents/id:42"}
        };
    }

    @Test(dataProvider = "legacyEvents")
    public void legacyModeWorksWithoutProjectAdminRole(String eventType, String expectedPath) {
        setInternalProperty("teamcity.internal.webhooks.useSuperUser", "true");
        rolesManager.stubs().method("findRoleById").with(eq("PROJECT_ADMIN")).will(returnValue(null));
        SProject project = project("_Root");
        AsyncEvent event = new AsyncEvent(eventType, 42L);

        String result = producer.getJson(project, event, "fields=id");

        Assertions.assertThat(superUserRequest).isTrue();
        Assertions.assertThat(requestUser).isNull();
        Assertions.assertThat(requestPath).isEqualTo(expectedPath);
        Assertions.assertThat(requestQuery).isEqualTo("fields=id");
        Assertions.assertThat(result).isEqualTo("{ \"eventType\" : \"" + eventType + "\", \"payload\" : {\"id\":42} }");

        setInternalProperty("teamcity.internal.webhooks.useSuperUser", "false");
        Assertions.assertThatThrownBy(() -> producer.getJson(project, event, "fields=id"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("PROJECT_ADMIN");
    }

    @Test
    public void legacyModeSkipsRoleAndProjectPermissionLookup() {
        setInternalProperty("teamcity.internal.webhooks.useSuperUser", "true");
        rolesManager.stubs().method("findRoleById").with(eq("PROJECT_ADMIN"))
                .will(throwException(new AssertionError("Legacy webhook mode must not look up PROJECT_ADMIN")));
        SProject unusedProject = (SProject)mock(SProject.class, "unusedProject").proxy();

        producer.getJson(unusedProject, new AsyncEvent(BUILD_STARTED, 42L, "project"), "");

        Assertions.assertThat(superUserRequest).isTrue();
        Assertions.assertThat(requestUser).isNull();
    }

    @Test
    public void oldEntryPointUsesTheWebhookConfigurationProject() {
        Mock child = mock(SProject.class, "child");
        child.stubs().method("getProjectId").will(returnValue("child"));
        child.stubs().method("getOwnParameters").will(returnValue(Collections.emptyMap()));
        SProject parent = project("parent", (SProject)child.proxy(), project("sibling"));
        child.stubs().method("getParentProject").will(returnValue(parent));
        projectManager.stubs().method("findProjectById").with(eq("child")).will(returnValue(child.proxy()));

        producer.getJson(new AsyncEvent(BUILD_STARTED, 42L, "child"), "fields=id");

        Assertions.assertThat(superUserRequest).isFalse();
        Assertions.assertThat(requestUser.getProjectsPermissions()).containsOnlyKeys("parent", "child", "sibling");
        Assertions.assertThat(requestUser.isPermissionGrantedForProject("sibling", Permission.VIEW_PROJECT)).isTrue();
    }

    @Test
    public void oldEntryPointUsesRootForAgentEvents() {
        projectManager.stubs().method("getRootProject").will(returnValue(project("_Root")));

        producer.getJson(new AsyncEvent(AGENT_REGISTRED, 42L), "fields=id");

        Assertions.assertThat(requestUser.getGlobalPermissions().toList()).containsExactly(Permission.VIEW_AGENT_DETAILS);
    }

    @Test
    public void oldEntryPointInLegacyModeSkipsProjectLookup() {
        setInternalProperty("teamcity.internal.webhooks.useSuperUser", "true");
        rolesManager.stubs().method("findRoleById").with(eq("PROJECT_ADMIN")).will(returnValue(null));

        producer.getJson(new AsyncEvent(BUILD_STARTED, 42L, "deleted"), "");

        Assertions.assertThat(superUserRequest).isTrue();
        Assertions.assertThat(requestUser).isNull();
    }

    @Test
    public void rejectsUserMutations() {
        producer.getJson(project("project"), new AsyncEvent(BUILD_STARTED, 42L, "project"), "");

        Assertions.assertThatThrownBy(() -> requestUser.addRole(RoleScope.globalScope(), (Role)projectAdmin.proxy()))
                .isInstanceOf(UnsupportedOperationException.class);
        Assertions.assertThatThrownBy(() -> requestUser.updateUserAccount("changed", "", ""))
                .isInstanceOf(UnsupportedOperationException.class);
        Assertions.assertThatThrownBy(() -> requestUser.setUserProperties(Collections.emptyMap()))
                .isInstanceOf(UnsupportedOperationException.class);
        Assertions.assertThatThrownBy(() -> requestUser.setNotificationRules("email", Collections.emptyList()))
                .isInstanceOf(UnsupportedOperationException.class);
        Assertions.assertThat(requestUser.getNotificationRules("email")).isEmpty();
        Assertions.assertThat(requestUser.getUserGroups()).isEmpty();
        assertReadOnly(requestUser);
    }

    @Test
    public void restFacadeUsesTransientUserWithoutAccessingUserModel() throws Exception {
        Mock responsibility = mock(ServerResponsibility.class);
        responsibility.stubs().method("getAllowedPermissions").will(returnValue(null));
        SecurityContextImpl securityContext = new SecurityContextImpl((ServerResponsibility)responsibility.proxy());
        AuthorityHolder originalAuthority = securityContext.getAuthorityHolder();
        Mock servletContext = mock(ServletContext.class, "internalRequestContext");
        servletContext.stubs().method("getContextPath").will(returnValue(""));
        // A strict mock fails on any attempt to load or save a user.
        UserModelEx userModel = (UserModelEx)mock(UserModelEx.class, "unusedUserModel").proxy();
        UrlMapping mapping = new UrlMapping();
        mapping.addHandler("/app/rest/**", new BaseController() {
            @Override
            protected ModelAndView doHandle(HttpServletRequest request, HttpServletResponse response) throws Exception {
                SUser user = SessionUser.getUser(request);
                Assertions.assertThat(user).isInstanceOf(WebhookUser.class);
                Assertions.assertThat(user.getId()).isNegative().isNotEqualTo(-42).isNotEqualTo(-1000).isNotEqualTo(-1);
                Assertions.assertThat(RestApiFacade.isInternal(request)).isTrue();
                Assertions.assertThat(securityContext.getAuthorityHolder().getAssociatedUser()).isSameAs(user);
                Assertions.assertThat(securityContext.getAuthorityHolder().isPermissionGrantedForProject("project", Permission.VIEW_PROJECT)).isTrue();
                Assertions.assertThat(securityContext.getAuthorityHolder().isPermissionGrantedForProject("sibling", Permission.VIEW_PROJECT)).isFalse();
                response.getWriter().write("{\"id\":42}");
                return null;
            }
        });
        RestApiFacade facade = new RestApiFacade(mapping, new FakeHttpRequestsFactory((ServletContext)servletContext.proxy()),
                userModel, securityContext);

        String result = new RestApiProducer(facade, (RolesManager)rolesManager.proxy(), (ProjectManager)projectManager.proxy())
                .getJson(project("project"), new AsyncEvent(BUILD_STARTED, 42L, "project"), "fields=id");

        Assertions.assertThat(result).contains("\"payload\" : {\"id\":42}");
        Assertions.assertThat(securityContext.getAuthorityHolder()).isSameAs(originalAuthority);
    }

    private SProject project(String id, SProject... descendants) {
        Mock project = mock(SProject.class, id);
        project.stubs().method("getProjectId").will(returnValue(id));
        project.stubs().method("getProjects").will(returnValue(Arrays.asList(descendants)));
        project.stubs().method("isRootProject").will(returnValue("_Root".equals(id)));
        project.stubs().method("getOwnParameters").will(returnValue(Collections.singletonMap(
                "teamcity.internal.webhooks.url", "https://webhook.invalid")));
        return (SProject)project.proxy();
    }

    private void assertReadOnly(SUser user) {
        for (Permission permission : Permission.values()) {
            if (!permission.isReadOnly()) {
                Assertions.assertThat(user.isPermissionGrantedGlobally(permission)).as(permission.name()).isFalse();
                Assertions.assertThat(user.isPermissionGrantedForAnyProject(permission)).as(permission.name()).isFalse();
            }
        }
    }
}
