package org.gotson.komga.domain.service

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

/**
 * 删除阶段安全闸门的纯单测。
 *
 * 这组判据守着「一次误扫 = 整片库被软删」那条线，必须有测试盯着：
 * 2026-11-27 的 13 万本就是这么没的。
 */
class DeletionGuardTest {
  @Test
  @DisplayName("扫描有不可访问路径时，一律拒绝删除")
  fun `incomplete scan blocks deletion`() {
    assertThat(deletionGuard(scannedCount = 100, existingCount = 100, failedVisits = 1)).isNotNull
    assertThat(deletionGuard(scannedCount = 0, existingCount = 100, failedVisits = 3)).isNotNull
  }

  @Test
  @DisplayName("扫出 0 个系列且无读失败 = 库真被清空，允许删除")
  fun `empty scan without failures is allowed`() {
    // 没有读失败时，0 个系列只能是用户清库；有读失败则一定是挂载问题，必须拦。
    assertThat(deletionGuard(scannedCount = 0, existingCount = 13_000, failedVisits = 0)).isNull()
    assertThat(deletionGuard(scannedCount = 0, existingCount = 13_000, failedVisits = 2)).isNotNull
  }

  @Test
  @DisplayName("消失数超过 100 且比例超过 5%：拒绝删除")
  fun `mass disappearance blocks deletion`() {
    // 1000 本里消失 500 本（50%）
    assertThat(deletionGuard(scannedCount = 500, existingCount = 1000, failedVisits = 0)).isNotNull
    // 20 万本里消失 1.18 万本（5.9%），绝对数与比例都过线
    assertThat(deletionGuard(scannedCount = 188_200, existingCount = 200_000, failedVisits = 0)).isNotNull
    // 边界：正好 5.0% 不算「超过」，放行（判据是 > 5%，不是 >=）
    assertThat(deletionGuard(scannedCount = 190_000, existingCount = 200_000, failedVisits = 0)).isNull()
  }

  @Test
  @DisplayName("正常增量删除放行")
  fun `normal deletion passes`() {
    // 10 万本里消失 50 本（0.05%）
    assertThat(deletionGuard(scannedCount = 99_950, existingCount = 100_000, failedVisits = 0)).isNull()
    // 小库：只消失 3 本
    assertThat(deletionGuard(scannedCount = 7, existingCount = 10, failedVisits = 0)).isNull()
  }

  @Test
  @DisplayName("空库首次扫描放行")
  fun `empty library passes`() {
    assertThat(deletionGuard(scannedCount = 0, existingCount = 0, failedVisits = 0)).isNull()
  }
}
