package com.straycat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.straycat.entity.VolunteerServiceReview;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface VolunteerServiceReviewMapper extends BaseMapper<VolunteerServiceReview> {

    /** 志愿者已通过审核的评价平均分；无评价返回 null */
    @Select("SELECT AVG(rating) FROM volunteer_service_review " +
            "WHERE volunteer_id = #{volunteerId} AND status = 1")
    Double avgRating(@Param("volunteerId") Long volunteerId);

    /** 已通过审核的评价条数，用于在档案页展示「N 条评价」 */
    @Select("SELECT COUNT(*) FROM volunteer_service_review " +
            "WHERE volunteer_id = #{volunteerId} AND status = 1")
    Integer countApproved(@Param("volunteerId") Long volunteerId);
}
