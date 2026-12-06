package cn.iocoder.yudao.module.guard.framework.security;

import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import org.springframework.stereotype.Component;

/** RPC 没有 admin-api 的用户类型前缀，也必须明确限制诊断权限的身份域。 */
@Component("guardAccessPolicy")
public class GuardAccessPolicy {
    public boolean isAdmin() {
        var user = SecurityFrameworkUtils.getLoginUser();
        return user != null && UserTypeEnum.ADMIN.getValue().equals(user.getUserType());
    }
}
