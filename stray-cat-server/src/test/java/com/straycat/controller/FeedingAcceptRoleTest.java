package com.straycat.controller;

import com.straycat.annotation.RequireRole;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 普通投喂接单的角色门槛回归保护。
 * 接单是写操作，必须是志愿者及以上（role>=1），防止被改回「登录即可接」。
 */
class FeedingAcceptRoleTest {

    @Test
    void acceptTaskRequiresVolunteerRole() throws Exception {
        Method method = FeedingController.class.getMethod(
                "acceptTask", Long.class, jakarta.servlet.http.HttpServletRequest.class);
        RequireRole role = method.getAnnotation(RequireRole.class);
        assertNotNull(role, "接单接口必须标注 @RequireRole");
        assertEquals(1, role.value(), "接单门槛必须是志愿者（role>=1）");
    }
}
