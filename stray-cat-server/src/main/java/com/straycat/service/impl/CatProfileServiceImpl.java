package com.straycat.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.straycat.client.RecognizerClient;
import com.straycat.common.HomeCache;
import com.straycat.common.ResultCode;
import com.straycat.entity.AdoptionApplication;
import com.straycat.entity.AdoptionCoAdopter;
import com.straycat.entity.AdoptionFollowUp;
import com.straycat.entity.CatLike;
import com.straycat.entity.CatProfile;
import com.straycat.entity.CatTip;
import com.straycat.entity.ExternalCatSource;
import com.straycat.entity.FeedingRecord;
import com.straycat.entity.FeedingTask;
import com.straycat.entity.HomeContent;
import com.straycat.entity.ShareLink;
import com.straycat.exception.BusinessException;
import com.straycat.mapper.AdoptionApplicationMapper;
import com.straycat.mapper.AdoptionCoAdopterMapper;
import com.straycat.mapper.AdoptionFollowUpMapper;
import com.straycat.mapper.CatCommentMapper;
import com.straycat.mapper.CatFeatureMapper;
import com.straycat.mapper.CatLikeMapper;
import com.straycat.mapper.CatProfileMapper;
import com.straycat.mapper.CatTipMapper;
import com.straycat.mapper.ExternalCatSourceMapper;
import com.straycat.mapper.FeedingRecordMapper;
import com.straycat.mapper.FeedingTaskMapper;
import com.straycat.mapper.HomeContentMapper;
import com.straycat.mapper.ShareLinkMapper;
import com.straycat.service.CatProfileService;
import com.straycat.service.CoinService;
import com.straycat.service.ContentSecurityService;
import com.straycat.util.CatLifeStatus;
import com.straycat.util.ImagePHashUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.geo.Circle;
import org.springframework.data.geo.Distance;
import org.springframework.data.geo.Metrics;
import org.springframework.data.geo.Point;
import org.springframework.data.redis.connection.RedisGeoCommands;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;
import java.io.File;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Service
public class CatProfileServiceImpl extends ServiceImpl<CatProfileMapper, CatProfile> implements CatProfileService {

    @Resource
    private RedisTemplate<String, Object> redisTemplate;

    @Resource
    private CoinService coinService;

    @Resource
    private ContentSecurityService contentSecurityService;

    @Resource
    private CatLikeMapper catLikeMapper;

    @Resource
    private CatCommentMapper catCommentMapper;

    @Resource
    private CatTipMapper catTipMapper;

    @Resource
    private FeedingTaskMapper feedingTaskMapper;

    @Resource
    private FeedingRecordMapper feedingRecordMapper;

    @Resource
    private AdoptionApplicationMapper adoptionApplicationMapper;

    @Resource
    private AdoptionFollowUpMapper adoptionFollowUpMapper;

    @Resource
    private AdoptionCoAdopterMapper adoptionCoAdopterMapper;

    @Resource
    private ShareLinkMapper shareLinkMapper;

    @Resource
    private HomeContentMapper homeContentMapper;

    @Resource
    private ExternalCatSourceMapper externalCatSourceMapper;

    @Resource
    private CatFeatureMapper catFeatureMapper;

    @Resource
    private RecognizerClient recognizerClient;

    @Resource
    private HomeCache homeCache;

    @Value("${file.upload-path:./uploads}")
    private String uploadPath;

    private static final String CAT_GEO_KEY = "cat:geo";

    /** 人气榜单接口一次最多返回多少只，防止前端传个大 limit 当列表刷 */
    private static final int POPULAR_LIMIT_MAX = 10;

    /** 上报时的图片与描述上限，与小程序端 picker 的 count 保持一致 */
    private static final int CAT_IMAGE_MAX = 3;

    private static final int ENV_IMAGE_MAX = 6;

    private static final int ENV_DESC_MIN = 10;

    private static final int ENV_DESC_MAX = 200;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteCatCascade(Long id) {
        if (id == null) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "缺少猫咪 id");
        }
        CatProfile cat = getById(id);
        if (cat == null) {
            throw new BusinessException(ResultCode.CAT_NOT_FOUND);
        }

        // 花纹样本必须先从识别服务移除（Python 会删行并重建 FAISS），否则识别还会匹配到已删猫。
        // 识别服务不可用时兜底删库内样本，下次预热会重建索引；可用但删除失败则整体回滚，不删猫。
        java.util.List<java.util.Map<String, Object>> samples = catFeatureMapper.samples(id);
        if (recognizerClient.isEnabled()) {
            for (java.util.Map<String, Object> sample : samples) {
                Object featureId = sample.get("feature_id");
                if (featureId == null) continue;
                JsonNode res = recognizerClient.deleteFeature(((Number) featureId).longValue());
                boolean ok = res != null && res.path("success").asBoolean(false);
                if (!ok) {
                    throw new BusinessException("花纹样本删除失败，已取消删除猫咪，请稍后重试");
                }
            }
        } else {
            log.warn("识别服务不可用，直接清理猫 #{} 的库内花纹样本（共 {} 条）", id, samples.size());
        }
        catFeatureMapper.deleteByCatId(id);

        // 直接依附猫咪的业务数据：硬删
        catLikeMapper.delete(new LambdaQueryWrapper<com.straycat.entity.CatLike>().eq(com.straycat.entity.CatLike::getCatId, id));
        catCommentMapper.delete(new LambdaQueryWrapper<com.straycat.entity.CatComment>().eq(com.straycat.entity.CatComment::getCatId, id));
        feedingTaskMapper.delete(new LambdaQueryWrapper<FeedingTask>().eq(FeedingTask::getCatId, id));
        feedingRecordMapper.delete(new LambdaQueryWrapper<FeedingRecord>().eq(FeedingRecord::getCatId, id));
        adoptionApplicationMapper.delete(new LambdaQueryWrapper<AdoptionApplication>().eq(AdoptionApplication::getCatId, id));
        adoptionFollowUpMapper.delete(new LambdaQueryWrapper<AdoptionFollowUp>().eq(AdoptionFollowUp::getCatId, id));
        adoptionCoAdopterMapper.delete(new LambdaQueryWrapper<AdoptionCoAdopter>().eq(AdoptionCoAdopter::getCatId, id));
        catTipMapper.delete(new LambdaQueryWrapper<CatTip>().eq(CatTip::getCatId, id));
        shareLinkMapper.delete(new LambdaQueryWrapper<ShareLink>()
                .eq(ShareLink::getBizType, "cat")
                .eq(ShareLink::getBizId, id));

        // 识别候选 / 外来线索 / 首页内容：保留记录但解绑或下线
        feedingRecordMapper.update(null, new LambdaUpdateWrapper<FeedingRecord>()
                .eq(FeedingRecord::getMatchedCatId, id)
                .set(FeedingRecord::getMatchedCatId, null));
        externalCatSourceMapper.update(null, new LambdaUpdateWrapper<ExternalCatSource>()
                .eq(ExternalCatSource::getReportType, 3)
                .eq(ExternalCatSource::getTargetId, id)
                .set(ExternalCatSource::getTargetId, null));
        homeContentMapper.update(null, new LambdaUpdateWrapper<HomeContent>()
                .eq(HomeContent::getLinkType, "cat")
                .like(HomeContent::getLinkUrl, "id=" + id)
                .set(HomeContent::getStatus, 0));

        // 缓存与附近的幽灵点
        try {
            redisTemplate.opsForGeo().remove(CAT_GEO_KEY, String.valueOf(id));
        } catch (Exception e) {
            log.warn("清理猫咪 GEO 缓存失败: id={}, err={}", id, e.getMessage());
        }
        homeCache.evictByPrefix("cat:stats:");
        homeCache.evictByPrefix(HomeCache.BOOTSTRAP_PREFIX);

        removeById(id);
        log.info("管理员删除猫咪 #{}（{}）完成", id, cat.getName());
    }

    @Override
    public List<CatProfile> getNearbyCats(double latitude, double longitude, double radius) {
        Circle circle = new Circle(new Point(longitude, latitude), new Distance(radius, Metrics.KILOMETERS));
        var results = redisTemplate.opsForGeo().radius(CAT_GEO_KEY, circle);
        
        if (results == null || results.getContent().isEmpty()) {
            return List.of();
        }

        List<Long> catIds = results.getContent().stream()
                .map(r -> Long.parseLong(String.valueOf(r.getContent().getName())))
                .collect(Collectors.toList());

        return listByIds(catIds);
    }

    @Override
    public List<CatProfile> getPopularCats(int limit) {
        int size = Math.min(Math.max(limit, 1), POPULAR_LIMIT_MAX);
        LambdaQueryWrapper<CatProfile> wrapper = new LambdaQueryWrapper<CatProfile>()
                // 已领养/回访中的猫已经不在野外，占人气位会让人白跑一趟
                .in(CatProfile::getLifeStatus,
                        CatLifeStatus.STRAYING, CatLifeStatus.FEEDING, CatLifeStatus.WAITING_ADOPTION)
                .orderByDesc(CatProfile::getLikeCount)
                .orderByDesc(CatProfile::getViewCount)
                .orderByAsc(CatProfile::getId)
                .last("LIMIT " + size);
        return list(wrapper);
    }

    @Override
    public Long reportCat(CatProfile catProfile) {
        catProfile.setImages(normalizeImages(catProfile.getImages(), CAT_IMAGE_MAX, "猫咪照片"));
        catProfile.setEnvironmentImages(normalizeImages(catProfile.getEnvironmentImages(), ENV_IMAGE_MAX, "周边环境照片"));
        if (catProfile.getEnvironmentImages() == null) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "请至少上传一张周边环境照片");
        }
        String envDesc = catProfile.getEnvironmentDesc() == null ? null : catProfile.getEnvironmentDesc().trim();
        if (envDesc == null || envDesc.isEmpty()) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "请填写周边环境描述");
        }
        if (envDesc.length() < ENV_DESC_MIN) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(),
                    "周边环境描述太短了，至少 " + ENV_DESC_MIN + " 个字");
        }
        if (envDesc.length() > ENV_DESC_MAX) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(),
                    "周边环境描述最多 " + ENV_DESC_MAX + " 个字");
        }
        catProfile.setEnvironmentDesc(envDesc);

        // 只传了一张封面图的老客户端，也补进多图字段，详情轮播不至于空着
        if (catProfile.getImages() == null && catProfile.getCoverImage() != null) {
            catProfile.setImages(catProfile.getCoverImage());
        }
        if (catProfile.getCoverImage() == null && catProfile.getImages() != null) {
            catProfile.setCoverImage(catProfile.getImages().split(",")[0]);
        }

        // 封面感知哈希：同图不同文件名的重复上报主要靠它拦截；读盘失败降级为不比对哈希
        Long phash = computeCoverPHash(catProfile.getCoverImage());
        if (phash != null) {
            catProfile.setCoverPhash(phash);
        }

        checkDuplicateReport(catProfile);

        contentSecurityService.check(catProfile.getDiscovererId(), ContentSecurityService.SCENE_PROFILE,
                catProfile.getName(), catProfile.getAgeEstimate(), catProfile.getBreed(),
                catProfile.getColor(), catProfile.getPersonality(),
                catProfile.getLocationDesc(), catProfile.getDescription(), envDesc);

        save(catProfile);

        // 添加到Redis GEO
        if (catProfile.getLatitude() != null && catProfile.getLongitude() != null) {
            redisTemplate.opsForGeo().add(CAT_GEO_KEY,
                    new Point(catProfile.getLongitude().doubleValue(), catProfile.getLatitude().doubleValue()),
                    catProfile.getId().toString());
        }

        coinService.grant(catProfile.getDiscovererId(), CoinService.REPORT_REWARD,
                CoinService.BIZ_REPORT, catProfile.getId(), "上报流浪猫");
        return catProfile.getId();
    }

    /**
     * 上报去重：与「流浪中/投喂中/待领养」的既有档案比较——
     * ① 封面照片一致（感知哈希汉明距离 ≤8，同一张照片重新上传也能拦住）；
     * ② 封面 URL 完全相同；
     * ③ 同名且距离 ≤200m。
     * 命中任一即拒绝重复上报。已领养/回访中的猫不参与比对（重新流浪属新上报场景）。
     */
    private void checkDuplicateReport(CatProfile catProfile) {
        List<CatProfile> candidates = this.list(new LambdaQueryWrapper<CatProfile>()
                .in(CatProfile::getLifeStatus, 0, 1, 2)
                .isNotNull(CatProfile::getName)
                .select(CatProfile::getId, CatProfile::getName, CatProfile::getCoverImage,
                        CatProfile::getCoverPhash, CatProfile::getLatitude,
                        CatProfile::getLongitude, CatProfile::getLocationDesc));
        for (CatProfile existing : candidates) {
            boolean samePhoto = phashEquals(catProfile.getCoverPhash(), existing.getCoverPhash())
                    || (catProfile.getCoverImage() != null
                        && catProfile.getCoverImage().equals(existing.getCoverImage()));
            boolean sameNameNearby = nameNearby(catProfile, existing);
            if (samePhoto) {
                log.info("拦截重复上报(照片一致): existingId={}, name={}", existing.getId(), existing.getName());
                throw new BusinessException(ResultCode.PARAM_ERROR.getCode(),
                        "这只猫咪（" + safeName(existing) + "）已经有人上报过了，请勿重复提交");
            }
            if (sameNameNearby) {
                log.info("拦截重复上报(同名同址): existingId={}, name={}", existing.getId(), existing.getName());
                throw new BusinessException(ResultCode.PARAM_ERROR.getCode(),
                        "附近已有同名猫咪（" + safeName(existing) + "）的档案，请勿重复提交");
            }
        }
    }

    private boolean phashEquals(Long newHash, Long existingHash) {
        return newHash != null && existingHash != null
                && ImagePHashUtil.hamming(newHash, existingHash) <= 8;
    }

    private boolean nameNearby(CatProfile incoming, CatProfile existing) {
        String name = incoming.getName() == null ? null : incoming.getName().trim();
        if (name == null || name.isEmpty() || !name.equals(existing.getName())) {
            return false;
        }
        if (incoming.getLatitude() == null || incoming.getLongitude() == null
                || existing.getLatitude() == null || existing.getLongitude() == null) {
            return false;
        }
        return distanceMeters(incoming.getLatitude().doubleValue(), incoming.getLongitude().doubleValue(),
                existing.getLatitude().doubleValue(), existing.getLongitude().doubleValue()) <= 200;
    }

    private String safeName(CatProfile cat) {
        return cat.getName() == null || cat.getName().isBlank() ? "未命名" : cat.getName();
    }

    /** 读封面文件并计算 dhash；路径非法/文件缺失/解析失败一律返回 null，不阻断上报 */
    private Long computeCoverPHash(String coverImage) {
        if (coverImage == null || !coverImage.startsWith("/uploads/")
                || coverImage.contains("..") || coverImage.contains("\\")) {
            return null;
        }
        try {
            File file = new File(new File(uploadPath).getAbsoluteFile(),
                    coverImage.substring("/uploads/".length()));
            if (!file.exists() || !file.isFile()) {
                return null;
            }
            return ImagePHashUtil.dhash(java.nio.file.Files.readAllBytes(file.toPath()));
        } catch (Exception e) {
            log.warn("计算封面感知哈希失败: {}", e.getMessage());
            return null;
        }
    }

    private double distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        double radLat1 = Math.toRadians(lat1);
        double radLat2 = Math.toRadians(lat2);
        double dLat = radLat2 - radLat1;
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(radLat1) * Math.cos(radLat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * 6371000 * Math.asin(Math.sqrt(a));
    }

    /**
     * 逗号分隔的图片路径去空、去重、限长；全部为空时返回 null，便于调用方区分"没传"和"传了空串"
     */
    private String normalizeImages(String raw, int max, String label) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        List<String> paths = Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .distinct()
                .collect(Collectors.toList());
        if (paths.isEmpty()) {
            return null;
        }
        if (paths.size() > max) {
            throw new BusinessException(ResultCode.PARAM_ERROR.getCode(), label + "最多 " + max + " 张");
        }
        return String.join(",", paths);
    }

    @Override
    public void updateLifeStatus(Long catId, Integer lifeStatus) {
        CatProfile cat = getById(catId);
        if (cat == null) {
            throw new BusinessException(ResultCode.CAT_NOT_FOUND);
        }
        if (lifeStatus == null) {
            throw new BusinessException(ResultCode.PARAM_MISSING.getCode(), "缺少生活状态");
        }
        if (!CatLifeStatus.canMove(cat.getLifeStatus(), lifeStatus)) {
            throw new BusinessException("不允许把猫咪状态从「" + CatLifeStatus.text(cat.getLifeStatus())
                    + "」改为「" + CatLifeStatus.text(lifeStatus) + "」");
        }
        cat.setLifeStatus(lifeStatus);
        cat.setUpdatedAt(LocalDateTime.now());
        updateById(cat);
    }

    @Override
    public CatProfile getDetail(Long catId, Long userId) {
        CatProfile cat = getById(catId);
        if (cat == null) {
            return null;
        }
        baseMapper.addViewCount(catId);
        cat.setViewCount((cat.getViewCount() == null ? 0 : cat.getViewCount()) + 1);
        cat.setLiked(userId != null && catLikeMapper.selectCount(new LambdaQueryWrapper<CatLike>()
                .eq(CatLike::getCatId, catId)
                .eq(CatLike::getUserId, userId)) > 0);
        return cat;
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public boolean toggleLike(Long catId, Long userId) {
        CatProfile cat = getById(catId);
        if (cat == null) {
            throw new BusinessException(ResultCode.CAT_NOT_FOUND);
        }
        LambdaQueryWrapper<CatLike> wrapper = new LambdaQueryWrapper<CatLike>()
                .eq(CatLike::getCatId, catId)
                .eq(CatLike::getUserId, userId);
        CatLike existing = catLikeMapper.selectOne(wrapper);
        if (existing != null) {
            catLikeMapper.deleteById(existing.getId());
            baseMapper.addLikeCount(catId, -1);
            return false;
        }
        CatLike like = new CatLike();
        like.setCatId(catId);
        like.setUserId(userId);
        like.setCreatedAt(LocalDateTime.now());
        catLikeMapper.insert(like);
        baseMapper.addLikeCount(catId, 1);
        return true;
    }
}
