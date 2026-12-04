package io.dataease.system.manage;

import io.dataease.api.permissions.role.dto.UserRequest;
import io.dataease.api.permissions.user.bo.UserOrgItem;
import io.dataease.api.permissions.user.dto.EnableSwitchRequest;
import io.dataease.api.permissions.user.dto.LangSwitchRequest;
import io.dataease.api.permissions.user.dto.ModifyPwdRequest;
import io.dataease.api.permissions.user.dto.UserCreator;
import io.dataease.api.permissions.user.dto.UserEditor;
import io.dataease.api.permissions.user.dto.UserGridRequest;
import io.dataease.api.permissions.user.vo.CurIpVO;
import io.dataease.api.permissions.user.vo.CurUserVO;
import io.dataease.api.permissions.user.vo.UserFormVO;
import io.dataease.api.permissions.user.vo.UserGridRoleItem;
import io.dataease.api.permissions.user.vo.UserGridVO;
import io.dataease.api.permissions.user.vo.UserItemVO;
import io.dataease.api.permissions.user.vo.UserOptionVO;
import io.dataease.constant.LogOT;
import io.dataease.exception.DEException;
import io.dataease.i18n.LanguageUtils;
import io.dataease.log.manage.InternalLogManage;
import io.dataease.login.InternalMfaService;
import io.dataease.login.InternalPasswordUtils;
import io.dataease.permission.util.V3UserUtil;
import io.dataease.result.PageResult;
import io.dataease.system.dao.auto.entity.SysUser;
import io.dataease.system.dao.auto.entity.SysRole;
import io.dataease.system.dao.auto.entity.SysUserRole;
import io.dataease.system.dao.auto.mapper.InternalPermissionRepository;
import io.dataease.system.dao.auto.mapper.SysUserRepository;
import io.dataease.system.dao.auto.mapper.SysUserRoleRepository;
import io.dataease.utils.CacheUtils;
import io.dataease.utils.IDUtils;
import io.dataease.utils.IPUtils;
import io.dataease.utils.RsaUtils;
import jakarta.annotation.Resource;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static io.dataease.constant.CacheConstant.UserCacheConstant.USER_COMMUNITY_LANGUAGE;

/** 内部用户管理，注册为 userServer 后社区替补用户接口自动失效。 */
@RestController("userServer")
@RequestMapping("/user")
public class InternalUserServer {

    @Resource
    private InternalManagementAccess managementAccess;

    @Resource
    private InternalPermissionRepository roleRepository;
    @Resource
    private SysUserRoleRepository userRoleRepository;

    @Resource
    private SysUserRepository userRepository;

    @Resource
    private Environment environment;

    @Resource
    private InternalLogManage logManage;

    @Resource
    private InternalSysVariableService variableService;

    @Resource
    private InternalMfaService mfa;

    @GetMapping("/info")
    public CurUserVO info() {
        SysUser user = currentUser();
        CurUserVO vo = new CurUserVO();
        vo.setId(user.getId());
        vo.setName(user.getName());
        vo.setOid(user.getOid());
        vo.setLanguage(language(user));
        return vo;
    }

    @GetMapping("/personInfo")
    public UserFormVO personInfo() {
        SysUser user = currentUser();
        UserFormVO vo = form(user);
        vo.setIp(IPUtils.get());
        vo.setModel("internal");
        vo.setMfaEnable(mfa.isBound(user.getId()));
        return vo;
    }

    @GetMapping("/ipInfo")
    public CurIpVO ipInfo() {
        SysUser user = currentUser();
        CurIpVO vo = new CurIpVO();
        vo.setAccount(user.getAccount());
        vo.setName(user.getName());
        vo.setIp(IPUtils.get());
        return vo;
    }

    @PostMapping("/switchLanguage")
    public void switchLanguage(@RequestBody LangSwitchRequest request) {
        String lang = LanguageUtils.requireSupported(request == null ? null : request.getLang());
        CacheUtils.put(USER_COMMUNITY_LANGUAGE, String.valueOf(currentUser().getId()), lang);
    }

    @PostMapping("/pager/{goPage}/{pageSize}")
    public PageResult<UserGridVO> pager(@PathVariable int goPage, @PathVariable int pageSize,
                                        @RequestBody UserGridRequest request) {
        managementAccess.requireAdministrator();
        String keyword = request == null ? null : request.getKeyword();
        List<SysUser> all = userRepository.findAllByDeleteFlagFalse().stream()
                .filter(user -> keyword == null || keyword.isBlank()
                        || (user.getName() != null && user.getName().contains(keyword))
                        || (user.getAccount() != null && user.getAccount().contains(keyword)))
                .sorted((a, b) -> Long.compare(b.getCreateTime() == null ? 0 : b.getCreateTime(),
                        a.getCreateTime() == null ? 0 : a.getCreateTime()))
                .collect(Collectors.toList());
        int from = Math.max(0, (goPage - 1) * pageSize);
        List<SysUser> page = from >= all.size() ? Collections.emptyList()
                : all.subList(from, Math.min(from + pageSize, all.size()));
        Map<Long, List<UserGridRoleItem>> roles = rolesForUsers(page.stream().map(SysUser::getId).toList());
        List<UserGridVO> rows = page.stream().map(user -> grid(user, roles.getOrDefault(user.getId(), List.of()))).toList();
        return new PageResult<>(new ArrayList<>(rows), (long) all.size(), PageRequest.of(Math.max(0, goPage - 1), pageSize));
    }

    @PostMapping("/mumberPager/{goPage}/{pageSize}")
    public PageResult<UserGridVO> memberPager(@PathVariable int goPage, @PathVariable int pageSize,
                                              @RequestBody UserGridRequest request) {
        return pager(goPage, pageSize, request);
    }

    @GetMapping("/queryById/{id}")
    public UserFormVO queryById(@PathVariable Long id) {
        managementAccess.requireAdministrator();
        return form(findUser(id));
    }

    @PostMapping("/create")
    @Transactional
    public String create(@RequestBody UserCreator creator) {
        managementAccess.requireAdministrator();
        if (creator == null || creator.getAccount() == null || creator.getAccount().isBlank()) {
            DEException.throwException("账号不能为空");
        }
        if (userRepository.findByAccountAndDeleteFlagFalse(creator.getAccount()).isPresent()) {
            DEException.throwException("账号已存在");
        }
        SysUser user = newUser(creator.getAccount(), creator.getName());
        user.setEmail(creator.getEmail());
        user.setPhonePrefix(creator.getPhonePrefix());
        user.setPhone(creator.getPhone());
        user.setEnable(creator.getEnable() == null || creator.getEnable());
        userRepository.save(user);
        updateRoles(user, creator.getRoleIds());
        variableService.saveUserVariables(user.getId(), creator.getVariables());
        logManage.record(LogOT.CREATE, "创建用户: " + creator.getAccount());
        return String.valueOf(user.getId());
    }

    @PostMapping("/edit")
    @Transactional
    public void edit(@RequestBody UserEditor editor) {
        managementAccess.requireAdministrator();
        SysUser user = userRepository.findById(editor.getId())
                .orElseThrow(() -> DEException.getException("用户不存在"));
        if (Boolean.FALSE.equals(editor.getEnable())) protectBuiltInAdmin(user);
        if (editor.getName() != null) user.setName(editor.getName());
        if (editor.getEmail() != null) user.setEmail(editor.getEmail());
        if (editor.getPhonePrefix() != null) user.setPhonePrefix(editor.getPhonePrefix());
        if (editor.getPhone() != null) user.setPhone(editor.getPhone());
        if (editor.getEnable() != null) user.setEnable(editor.getEnable());
        user.setUpdateTime(System.currentTimeMillis());
        userRepository.save(user);
        updateRoles(user, editor.getRoleIds());
        variableService.saveUserVariables(user.getId(), editor.getVariables());
        logManage.record(LogOT.MODIFY, "编辑用户: " + user.getAccount());
    }

    private void updateRoles(SysUser user, List<Long> requested) {
        if (requested == null) return;
        Set<Long> roleIds = new java.util.LinkedHashSet<>(requested);
        if ("admin".equals(user.getAccount()) && !roleIds.contains(InternalBuiltInRoles.ADMINISTRATOR)) {
            throw InternalManagementAccess.forbidden();
        }
        if (roleIds.contains(null) || roleRepository.findAllById(roleIds).stream()
                .filter(role -> Boolean.FALSE.equals(role.getDeleteFlag())).count() != roleIds.size()) {
            throw DEException.of(io.dataease.exception.ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
        }
        List<SysUserRole> existing = userRoleRepository.findByUserId(user.getId());
        Set<Long> existingIds = existing.stream().map(SysUserRole::getRoleId).collect(Collectors.toSet());
        userRoleRepository.deleteAll(existing.stream().filter(link -> !roleIds.contains(link.getRoleId())).toList());
        for (Long roleId : roleIds) {
            if (existingIds.contains(roleId)) continue;
            SysUserRole link = new SysUserRole();
            link.setId(IDUtils.snowID());
            link.setUserId(user.getId());
            link.setRoleId(roleId);
            userRoleRepository.save(link);
        }
    }

    @PostMapping("/personEdit")
    public void personEdit(@RequestBody UserEditor editor) {
        SysUser user = currentUser();
        if (editor.getName() != null) user.setName(editor.getName());
        if (editor.getEmail() != null) user.setEmail(editor.getEmail());
        if (editor.getPhone() != null) user.setPhone(editor.getPhone());
        user.setUpdateTime(System.currentTimeMillis());
        userRepository.save(user);
    }

    @PostMapping("/delete/{id}")
    public void delete(@PathVariable Long id) {
        managementAccess.requireAdministrator();
        SysUser user = userRepository.findById(id).orElseThrow(() -> DEException.getException("用户不存在"));
        protectBuiltInAdmin(user);
        user.setDeleteFlag(true);
        userRepository.save(user);
        logManage.record(LogOT.DELETE, "删除用户: " + user.getAccount());
    }

    @PostMapping("/batchDel")
    @Transactional
    public void batchDel(@RequestBody List<Long> ids) {
        managementAccess.requireAdministrator();
        if (ids == null) return;
        ids.forEach(this::delete);
    }

    @PostMapping("/enable")
    public void enable(@RequestBody EnableSwitchRequest request) {
        managementAccess.requireAdministrator();
        SysUser user = userRepository.findById(request.getId())
                .orElseThrow(() -> DEException.getException("用户不存在"));
        if (!Boolean.TRUE.equals(request.getEnable())) protectBuiltInAdmin(user);
        user.setEnable(request.getEnable());
        userRepository.save(user);
    }

    @PostMapping("/role/option")
    public List<UserItemVO> optionForRole(@RequestBody UserRequest request) {
        managementAccess.requireAdministrator();
        Set<Long> assigned = assignedUsers(request);
        return userRepository.findAllByDeleteFlagFalse().stream()
                .filter(user -> !assigned.contains(user.getId())).map(this::item).toList();
    }

    @PostMapping("/role/selected/{goPage}/{pageSize}")
    public PageResult<UserItemVO> selectedForRole(@PathVariable int goPage, @PathVariable int pageSize,
                                                  @RequestBody UserRequest request) {
        managementAccess.requireAdministrator();
        Set<Long> assigned = assignedUsers(request);
        List<UserItemVO> all = userRepository.findAllByDeleteFlagFalse().stream()
                .filter(user -> assigned.contains(user.getId()))
                .map(this::item).collect(Collectors.toList());
        int from = Math.max(0, (goPage - 1) * pageSize);
        List<UserItemVO> page = from >= all.size() ? Collections.emptyList()
                : all.subList(from, Math.min(from + pageSize, all.size()));
        return new PageResult<>(new ArrayList<>(page), (long) all.size(),
                PageRequest.of(Math.max(0, goPage - 1), pageSize));
    }

    private Set<Long> assignedUsers(UserRequest request) {
        if (request == null || request.getRid() == null) return Set.of();
        return userRoleRepository.findByRoleId(request.getRid()).stream()
                .map(SysUserRole::getUserId).collect(Collectors.toSet());
    }

    @GetMapping("/query")
    public List<UserOptionVO> query() {
        return options();
    }

    @GetMapping("/byCurOrg")
    public List<UserOptionVO> byCurOrg() {
        return options();
    }

    @GetMapping("/queryByAccount/{account}")
    public CurUserVO queryByAccount(@PathVariable String account) {
        SysUser user = userRepository.findByAccountAndDeleteFlagFalse(account)
                .orElseThrow(() -> DEException.getException("用户不存在"));
        CurUserVO vo = new CurUserVO();
        vo.setId(user.getId());
        vo.setName(user.getName());
        vo.setOid(user.getOid());
        vo.setLanguage(language(user));
        return vo;
    }

    @GetMapping("/defaultPwd")
    public String defaultPwd() {
        managementAccess.requireAdministrator();
        return defaultPassword();
    }

    @PostMapping("/resetPwd/{id}")
    public void resetPwd(@PathVariable Long id) {
        managementAccess.requireAdministrator();
        SysUser user = userRepository.findById(id).orElseThrow(() -> DEException.getException("用户不存在"));
        protectBuiltInAdmin(user);
        user.setPwdHash(InternalPasswordUtils.hash(defaultPassword()));
        userRepository.save(user);
    }

    private void protectBuiltInAdmin(SysUser user) {
        if ("admin".equals(user.getAccount())) throw InternalManagementAccess.forbidden();
    }

    @PostMapping("/unlock/{id}")
    public void unlock(@PathVariable Long id) {
        managementAccess.requireAdministrator();
        // 内部实现暂不做失败锁定。
    }

    @PostMapping("/modifyPwd")
    public void modifyPwd(@RequestBody ModifyPwdRequest request) {
        SysUser user = currentUser();
        String currentPassword;
        String newPassword;
        try {
            currentPassword = RsaUtils.decryptStr(request.getPwd());
            newPassword = RsaUtils.decryptStr(request.getNewPwd());
        } catch (RuntimeException invalidInput) {
            throw DEException.of(io.dataease.exception.ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
        }
        if (currentPassword == null || !InternalPasswordUtils.matches(currentPassword, user.getPwdHash())) {
            throw InternalManagementAccess.forbidden();
        }
        if (newPassword == null || newPassword.isBlank() || newPassword.length() < 8 || newPassword.length() > 20) {
            throw DEException.of(io.dataease.exception.ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
        }
        user.setPwdHash(InternalPasswordUtils.hash(newPassword));
        userRepository.save(user);
    }

    @PostMapping("/switch/{id}")
    public void switchOrg(@PathVariable Long id) {
        // 内部版本只有一个默认组织。
    }

    /** 钉钉 origin 编号，与上游前端 bind.ts 的映射保持一致。 */
    private static final int ORIGIN_DINGTALK = 5;

    @GetMapping("/bindStatus")
    public List<Integer> bindStatus() {
        // 如实反映当前账号的绑定状态：只有真正绑定了钉钉才返回 [5]。
        SysUser user = currentUser();
        return StringUtils.hasText(user.getDingtalkUserid())
                ? Collections.singletonList(ORIGIN_DINGTALK) : Collections.emptyList();
    }

    @PostMapping("/unBind/{origin}")
    public void unBind(@PathVariable Integer origin) {
        if (!Integer.valueOf(ORIGIN_DINGTALK).equals(origin)) {
            throw DEException.of(io.dataease.exception.ErrorCategory.VALIDATION, "i18n_error_invalid_parameter");
        }
        SysUser user = currentUser();
        if (!StringUtils.hasText(user.getDingtalkUserid())) {
            // 未绑定无需解绑。
            return;
        }
        // 系统没有可靠字段证明该账号具备本地登录能力：自动开户使用随机初始密码，
        // 而 pwdHash 无法区分随机密码与用户后来设置的密码，默认密码校验通过/不通过都不能作为依据。
        // 无法确认解绑后仍有登录方式时拒绝自助解绑，不从 pwdHash 猜测，也不给出当前版本走不通的指引。
        DEException.throwException("无法确认当前账号有其他可用的登录方式，暂不支持自助解绑钉钉账号");
    }

    public SysUser newUser(String account, String name) {
        return newUser(account, name, defaultPassword());
    }

    public SysUser newUser(String account, String name, String initialPassword) {
        SysUser user = new SysUser();
        user.setId(IDUtils.snowID());
        user.setAccount(account);
        user.setName(name == null ? account : name);
        user.setPwdHash(InternalPasswordUtils.hash(initialPassword));
        user.setEnable(true);
        user.setOid(1L);
        user.setLanguage("zh-CN");
        user.setCreateBy(V3UserUtil.getUid());
        user.setCreateTime(System.currentTimeMillis());
        user.setDeleteFlag(false);
        return user;
    }

    public String defaultPassword() {
        String pwd = environment.getProperty("internal.default-pwd");
        return pwd == null || pwd.isBlank() ? "DataEase@2026" : pwd;
    }

    private SysUser currentUser() {
        Long uid = V3UserUtil.getUid();
        if (uid == null) {
            DEException.throwException("登录状态已失效");
        }
        return findUser(uid);
    }

    /** 兼容升级前 uid=1 的旧 token/旧数据，映射到当前 admin 用户。 */
    private SysUser findUser(Long id) {
        if (id == null) {
            DEException.throwException("登录状态已失效");
        }
        SysUser user = userRepository.findById(id).filter(u -> !Boolean.TRUE.equals(u.getDeleteFlag())).orElse(null);
        if (user == null && id == 1L) {
            user = userRepository.findByAccountAndDeleteFlagFalse("admin").orElse(null);
        }
        if (user == null) {
            DEException.throwException("用户不存在");
        }
        return user;
    }

    private String language(SysUser user) {
        Object cached = CacheUtils.get(USER_COMMUNITY_LANGUAGE, String.valueOf(user.getId()));
        return cached == null || cached.toString().isBlank()
                ? (user.getLanguage() == null ? "zh-CN" : user.getLanguage()) : cached.toString();
    }

    private UserFormVO form(SysUser user) {
        UserFormVO vo = new UserFormVO();
        vo.setId(user.getId());
        vo.setAccount(user.getAccount());
        vo.setName(user.getName());
        vo.setEmail(user.getEmail());
        vo.setPhone(user.getPhone());
        vo.setPhonePrefix(user.getPhonePrefix());
        vo.setEnable(user.getEnable());
        vo.setDefaultOid(user.getOid());
        vo.setOrgName("默认组织");
        vo.setRoleIds(rolesForUsers(List.of(user.getId())).getOrDefault(user.getId(), List.of())
                .stream().map(role -> String.valueOf(role.getId())).toList());
        vo.setVariables(variableService.variablesForUser(user.getId()));
        return vo;
    }

    private Map<Long, List<UserGridRoleItem>> rolesForUsers(List<Long> userIds) {
        if (userIds.isEmpty()) return Map.of();
        List<SysUserRole> memberships = userRoleRepository.findByUserIdIn(userIds);
        if (memberships.isEmpty()) return Map.of();
        Map<Long, SysRole> roles = roleRepository.findAllById(memberships.stream()
                        .map(SysUserRole::getRoleId).distinct().toList()).stream()
                .filter(role -> !Boolean.TRUE.equals(role.getDeleteFlag()))
                .collect(Collectors.toMap(SysRole::getId, role -> role));
        Map<Long, List<UserGridRoleItem>> result = new HashMap<>();
        for (SysUserRole membership : memberships) {
            SysRole role = roles.get(membership.getRoleId());
            if (role == null) continue;
            UserGridRoleItem item = new UserGridRoleItem();
            item.setId(role.getId());
            item.setName(role.getName());
            result.computeIfAbsent(membership.getUserId(), id -> new ArrayList<>()).add(item);
        }
        return result;
    }

    private UserGridVO grid(SysUser user, List<UserGridRoleItem> roles) {
        UserGridVO vo = new UserGridVO();
        vo.setId(user.getId());
        vo.setAccount(user.getAccount());
        vo.setName(user.getName());
        vo.setEmail(user.getEmail());
        vo.setPhone(user.getPhone());
        vo.setPhonePrefix(user.getPhonePrefix());
        vo.setEnable(user.getEnable());
        vo.setCreateTime(user.getCreateTime());
        vo.setOrigin(0);
        vo.setLocked(false);
        UserOrgItem org = new UserOrgItem();
        org.setId(user.getOid());
        org.setName("默认组织");
        vo.setOrgItem(org);
        vo.setRoleItems(roles);
        return vo;
    }

    private UserItemVO item(SysUser user) {
        UserItemVO vo = new UserItemVO();
        vo.setId(user.getId());
        vo.setAccount(user.getAccount());
        vo.setName(user.getName());
        vo.setEmail(user.getEmail());
        vo.setEnable(user.getEnable());
        return vo;
    }

    private List<UserOptionVO> options() {
        return userRepository.findAllByDeleteFlagFalse().stream().map(user -> {
            UserOptionVO vo = new UserOptionVO();
            vo.setId(user.getId());
            vo.setName(user.getName());
            vo.setAccount(user.getAccount());
            return vo;
        }).collect(Collectors.toList());
    }
}
