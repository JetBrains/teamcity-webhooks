package jetbrains.buildServer.webhook;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import jetbrains.buildServer.groups.UserGroup;
import jetbrains.buildServer.notification.NotificationRule;
import jetbrains.buildServer.notification.NotificationRulesHolder;
import jetbrains.buildServer.notification.WatchedBuilds;
import jetbrains.buildServer.serverSide.SBuildType;
import jetbrains.buildServer.serverSide.SProject;
import jetbrains.buildServer.serverSide.auth.Permission;
import jetbrains.buildServer.serverSide.auth.Permissions;
import jetbrains.buildServer.serverSide.auth.PermissionsBasedAuthorityHolder;
import jetbrains.buildServer.serverSide.auth.PermissionsHolder;
import jetbrains.buildServer.serverSide.auth.Role;
import jetbrains.buildServer.serverSide.auth.RoleEntry;
import jetbrains.buildServer.serverSide.auth.RoleScope;
import jetbrains.buildServer.serverSide.auth.RolesHolder;
import jetbrains.buildServer.serverSide.auth.UnmodifiablePermissionsHolder;
import jetbrains.buildServer.users.PropertyKey;
import jetbrains.buildServer.users.SUser;
import jetbrains.buildServer.users.User;
import jetbrains.buildServer.users.VcsUsernamePropertyKey;
import jetbrains.buildServer.vcs.SVcsModification;
import org.jetbrains.annotations.NotNull;

/**
 * An in-memory identity for reading webhook payloads, with no user-model or persistence services.
 */
final class WebhookUser extends PermissionsBasedAuthorityHolder implements SUser {
    private final UnmodifiablePermissionsHolder permissionsHolder;

    WebhookUser(SProject project, Role projectAdmin, boolean agentEvent) {
        Permissions projectPermissions = new Permissions(projectAdmin.getPermissions().toList().stream()
                .filter(Permission::isReadOnly)
                .filter(Permission::isProjectAssociationSupported)
                .collect(Collectors.toList()));
        Map<String, Permissions> projectsPermissions = new HashMap<>();
        projectsPermissions.put(project.getProjectId(), projectPermissions);
        for (SProject subproject : project.getProjects()) {
            projectsPermissions.put(subproject.getProjectId(), projectPermissions);
        }
        PermissionsHolder holder = new PermissionsHolder();
        // Agent registration events also cover unauthorized agents, which require the global read permission.
        holder.setPermissions(agentEvent && project.isRootProject()
                ? new Permissions(Permission.VIEW_AGENT_DETAILS) : Permissions.NO_PERMISSIONS, projectsPermissions);
        permissionsHolder = new UnmodifiablePermissionsHolder(holder);
    }

    @NotNull
    @Override
    protected UnmodifiablePermissionsHolder getPermissionsHolder() {
        return permissionsHolder;
    }

    @Override
    public User getAssociatedUser() {
        return this;
    }

    @Override
    public long getId() {
        // Negative IDs denote pseudo users; do not reuse the superuser, guest or unknown-user IDs.
        return Long.MIN_VALUE;
    }

    @Override
    public String getUsername() {
        return "system webhook user";
    }

    @Override
    public String getName() {
        return getUsername();
    }

    @Override
    public String getDescriptiveName() {
        return getUsername();
    }

    @Override
    public String getExtendedName() {
        return getUsername();
    }

    @Override
    public String describe(boolean verbose) {
        return getUsername();
    }

    @Override
    public String getRealm() {
        return null;
    }

    @Override
    public String getEmail() {
        return null;
    }

    @Override
    public Date getLastLoginTimestamp() {
        return null;
    }

    @Override
    public String getPropertyValue(PropertyKey propertyKey) {
        return null;
    }

    @Override
    public boolean getBooleanProperty(PropertyKey propertyKey) {
        return false;
    }

    @Override
    public Map<PropertyKey, String> getProperties() {
        return Collections.emptyMap();
    }

    @Override
    public List<String> getVisibleProjects() {
        return getProjectsPermissions().keySet().stream()
                .filter(id -> isPermissionGrantedForProject(id, Permission.VIEW_PROJECT))
                .collect(Collectors.toList());
    }

    @Override
    public List<String> getAllProjects() {
        return new ArrayList<>(getProjectsPermissions().keySet());
    }

    @Override
    public List<SVcsModification> getVcsModifications(int numberOfActiveDays) {
        return Collections.emptyList();
    }

    @Override
    public List<SVcsModification> getAllModifications() {
        return Collections.emptyList();
    }

    @Override
    public List<String> getProjectsOrder() {
        return Collections.emptyList();
    }

    @Override
    public String getBlockState(String blockType) {
        return null;
    }

    @Override
    public List<UserGroup> getUserGroups() {
        return Collections.emptyList();
    }

    @Override
    public List<UserGroup> getAllUserGroups() {
        return Collections.emptyList();
    }

    @Override
    public List<VcsUsernamePropertyKey> getVcsUsernameProperties() {
        return Collections.emptyList();
    }

    @Override
    public List<SBuildType> getOrderedBuildTypes(SProject project) {
        return Collections.emptyList();
    }

    @Override
    public Collection<SBuildType> getBuildTypesOrder(SProject project) {
        return Collections.emptyList();
    }

    @Override
    public boolean isHighlightRelatedDataInUI() {
        return false;
    }

    @Override
    public boolean isGuest() {
        return false;
    }

    @Override
    public Collection<Role> getRolesWithScope(RoleScope scope) {
        return Collections.emptyList();
    }

    @Override
    public Collection<RoleScope> getScopes() {
        return Collections.emptyList();
    }

    @Override
    public Collection<RoleEntry> getRoles() {
        return Collections.emptyList();
    }

    @Override
    public boolean isSystemAdministratorRoleGranted() {
        return false;
    }

    @Override
    public boolean isSystemAdministratorRoleGrantedDirectly() {
        return false;
    }

    @Override
    public boolean isSystemAdministratorRoleInherited() {
        return false;
    }

    @Override
    public Collection<RolesHolder> getParentHolders() {
        return Collections.emptyList();
    }

    @Override
    public Collection<RolesHolder> getAllParentHolders() {
        return Collections.emptyList();
    }

    @Override
    public List<NotificationRule> getNotificationRules(String notifierType) {
        return Collections.emptyList();
    }

    @Override
    public Collection<Long> findConflictingRules(String notifierType, WatchedBuilds watch) {
        return Collections.emptyList();
    }

    @Override
    public NotificationRule findRuleById(long ruleId) {
        return null;
    }

    @Override
    public List<NotificationRulesHolder> getParentRulesHolders() {
        return Collections.emptyList();
    }

    @Override
    public List<NotificationRulesHolder> getAllParentRulesHolders() {
        return Collections.emptyList();
    }

    @Override
    public void updateUserAccount(String username, String name, String email) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void setUserProperties(Map<? extends PropertyKey, String> properties) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void setUserProperty(PropertyKey propertyKey, String value) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void deleteUserProperty(PropertyKey propertyKey) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void setPassword(String password) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void setProjectsOrder(List<String> projectsOrder) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void setVisibleProjects(Collection<String> visibleProjects) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void hideProject(String projectId) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void hideProjects(Collection<String> projectIds) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void setLastLoginTimestamp(Date timestamp) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void setBlockState(String blockType, String blockState) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void setBuildTypesOrder(SProject project, List<SBuildType> visible, List<SBuildType> invisible) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void addRole(RoleScope scope, Role role) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void removeRole(RoleScope scope, Role role) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void removeRole(Role role) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void removeRoles(RoleScope scope) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void setNotificationRules(String notifierType, List<NotificationRule> rules) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void removeRule(long ruleId) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void removeRule(NotificationRule rule) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public void applyOrder(String notifierType, long[] ruleIds) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }

    @Override
    public long addNewRule(String notifierType, NotificationRule rule) {
        throw new UnsupportedOperationException("Webhook users are read-only");
    }
}

