package com.straycat.request;

import lombok.Data;

/**
 * 志愿者申请上门喂养接单权限。
 */
@Data
public class HomeFeedingPermissionApplyRequest {

    /** 可服务区域，如「杭州市拱墅区、西湖区」 */
    private String serviceRegions;

    /** 可服务时段，如「工作日 18:00 后 / 周末全天」 */
    private String serviceTime;

    /** 养猫经验：年限、是否自有猫、养过几只 */
    private String catExperience;

    /** 上门喂养经验，首次申请可留空或填「无」 */
    private String visitExperience;

    /** 交通方式：步行 / 电动车 / 自驾 / 公共交通 */
    private String transport;

    /** 应急处理：猫走失或突发疾病时怎么处理 */
    private String emergencyPlan;

    /** 是否勾选三项承诺 */
    private Boolean promiseAccepted;
}
