package com.straycat.request;

import lombok.Data;

/**
 * 管理员授予/撤销上门喂养接单权限。
 */
@Data
public class HomeFeedingPermissionRequest {

    private Long userId;

    /** true 授予 / false 撤销 */
    private Boolean enabled;

    /** 撤销原因，撤销时必填；直接授予时作为留痕备注 */
    private String reason;
}
