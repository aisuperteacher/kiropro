package com.example.sm4.util;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.service.IService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 数据迁移工具类
 * 用于上线前批量加密现有数据
 */
@Slf4j
public class DataMigrationUtil {

    /**
     * 批量加密数据
     * 将明文数据读取出来，加密后更新到数据库
     * 
     * @param service MyBatis-Plus Service
     * @param batchSize 批处理大小
     * @param <T> 实体类型
     * @return 处理的记录数
     */
    @Transactional(rollbackFor = Exception.class)
    public static <T> int batchEncryptData(IService<T> service, int batchSize) {
        AtomicInteger totalCount = new AtomicInteger(0);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failCount = new AtomicInteger(0);

        try {
            long total = service.count();
            log.info("Total records to encrypt: {}", total);

            int currentPage = 1;
            boolean hasMore = true;

            while (hasMore) {
                // 分页查询
                QueryWrapper<T> queryWrapper = new QueryWrapper<>();
                queryWrapper.last("LIMIT " + ((currentPage - 1) * batchSize) + ", " + batchSize);
                List<T> records = service.list(queryWrapper);

                if (records == null || records.isEmpty()) {
                    hasMore = false;
                    break;
                }

                log.info("Processing page: {}, records: {}", currentPage, records.size());

                // 批量更新
                for (T record : records) {
                    try {
                        // 这里会触发拦截器，自动加密
                        boolean success = service.updateById(record);
                        totalCount.incrementAndGet();
                        if (success) {
                            successCount.incrementAndGet();
                        } else {
                            failCount.incrementAndGet();
                            log.warn("Failed to update record: {}", record);
                        }
                    } catch (Exception e) {
                        failCount.incrementAndGet();
                        log.error("Error encrypting record: {}", record, e);
                    }
                }

                log.info("Page {} processed. Success: {}, Failed: {}", 
                        currentPage, successCount.get(), failCount.get());

                if (records.size() < batchSize) {
                    hasMore = false;
                }

                currentPage++;

                // 防止一次性处理过多数据，添加延迟
                if (hasMore) {
                    Thread.sleep(100);
                }
            }

            log.info("Encryption completed. Total: {}, Success: {}, Failed: {}", 
                    totalCount.get(), successCount.get(), failCount.get());

        } catch (Exception e) {
            log.error("Batch encryption failed", e);
            throw new RuntimeException("Batch encryption failed", e);
        }

        return successCount.get();
    }

    /**
     * 验证加密数据的一致性
     * 比较主表和明文表的记录数
     */
    public static <T> boolean validateDataConsistency(IService<T> mainService, IService<T> plaintextService) {
        try {
            long mainCount = mainService.count();
            long plaintextCount = plaintextService.count();

            log.info("Main table count: {}, Plaintext table count: {}", mainCount, plaintextCount);

            boolean consistent = mainCount == plaintextCount;
            if (consistent) {
                log.info("Data consistency validation PASSED");
            } else {
                log.error("Data consistency validation FAILED. Count mismatch!");
            }

            return consistent;
        } catch (Exception e) {
            log.error("Data consistency validation error", e);
            return false;
        }
    }

    /**
     * 同步数据到明文表
     * 在加密前，将主表数据备份到明文表
     */
    @Transactional(rollbackFor = Exception.class)
    public static <T> int syncToPlaintextTable(IService<T> mainService, IService<T> plaintextService, int batchSize) {
        AtomicInteger totalCount = new AtomicInteger(0);

        try {
            long total = mainService.count();
            log.info("Total records to sync: {}", total);

            int currentPage = 1;
            boolean hasMore = true;

            while (hasMore) {
                QueryWrapper<T> queryWrapper = new QueryWrapper<>();
                queryWrapper.last("LIMIT " + ((currentPage - 1) * batchSize) + ", " + batchSize);
                List<T> records = mainService.list(queryWrapper);

                if (records == null || records.isEmpty()) {
                    hasMore = false;
                    break;
                }

                log.info("Syncing page: {}, records: {}", currentPage, records.size());

                // 批量插入到明文表
                boolean success = plaintextService.saveBatch(records);
                if (success) {
                    totalCount.addAndGet(records.size());
                }

                if (records.size() < batchSize) {
                    hasMore = false;
                }

                currentPage++;

                if (hasMore) {
                    Thread.sleep(100);
                }
            }

            log.info("Sync completed. Total records synced: {}", totalCount.get());

        } catch (Exception e) {
            log.error("Sync to plaintext table failed", e);
            throw new RuntimeException("Sync failed", e);
        }

        return totalCount.get();
    }
}
