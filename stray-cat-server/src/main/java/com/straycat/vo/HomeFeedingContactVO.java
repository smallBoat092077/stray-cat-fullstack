package com.straycat.vo;

import lombok.Data;

/**
 * 完整联系方式返回体。只在通过服务端鉴权并写审计后返回。
 */
@Data
public class HomeFeedingContactVO {

    /** 1 微信 / 2 手机 */
    private Integer contactType;

    /** 明文联系方式（微信或手机号） */
    private String value;

    /** 门牌等详细地址明文，审核通过后一并给出，便于上门 */
    private String addressDetail;
}
