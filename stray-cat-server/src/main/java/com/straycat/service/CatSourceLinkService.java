package com.straycat.service;

import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.straycat.entity.CatSourceLink;
import com.straycat.request.CatLinkBackfillRequest;
import com.straycat.request.CatLinkImportRequest;
import com.straycat.request.CatLinkSaveRequest;

import java.util.List;
import java.util.Map;

public interface CatSourceLinkService {

    /** 批量导入（自动识别 JSON / CSV / 纯文本链接），返回 total/imported/skipped */
    Map<String, Object> importLinks(Long userId, CatLinkImportRequest request);

    /** 分页列表 */
    Page<CatSourceLink> list(Integer status, Integer hasToken, String keyword,
                             Integer pageNum, Integer pageSize);

    /** 单条详情 */
    CatSourceLink detail(Long id);

    /** 统计：各状态数量、含 token 数量、总数 */
    Map<String, Object> stats();

    /** 重新检测/刷新状态（校验 token、是否 explore 链接），返回更新后的记录 */
    CatSourceLink check(Long id);

    /** 批量检测，返回更新数量 */
    int checkBatch(List<Long> ids);

    /** 手工新增或编辑，返回 id */
    Long save(Long userId, CatLinkSaveRequest request);

    /** 回填链接到线索 sourceUrl，返回 {updated, skipped} */
    Map<String, Object> backfill(Long userId, CatLinkBackfillRequest request);

    /** 导出待采集清单（CSV 文本） */
    String exportPending(String platform);

    /** 单条删除 */
    void delete(Long id);

    /** 批量删除，返回实际删除数 */
    int batchDelete(List<Long> ids);
}
