package com.example.dinoroar.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * 写作伙伴专属 Room 迁移集合（独立拆出避免 DinoDatabase.kt 越过 500 行红线）。
 */
object AiRoomMigrations {
    val MIGRATION_21_22 = object : Migration(21, 22) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 无损扩列补齐情绪熔断与看图互动层 1 彩蛋字段
            db.execSQL("ALTER TABLE `ai_feedbacks` ADD COLUMN `responseMode` TEXT NOT NULL DEFAULT 'normal'")
            db.execSQL("ALTER TABLE `ai_feedbacks` ADD COLUMN `comfortLetter` TEXT")
            db.execSQL("ALTER TABLE `ai_feedbacks` ADD COLUMN `photoPlaysJson` TEXT NOT NULL DEFAULT '[]'")
            db.execSQL("ALTER TABLE `ai_feedbacks` ADD COLUMN `analyzedImageCount` INTEGER NOT NULL DEFAULT 0")

            // 新增单图多花样持久化缓存表（L3 会话临时区，退登/换号/切服整库清空）
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `ai_photo_plays` (
                    `id` INTEGER NOT NULL,
                    `logUuid` TEXT NOT NULL,
                    `attachmentUuid` TEXT NOT NULL,
                    `playMode` TEXT NOT NULL,
                    `lensLabel` TEXT NOT NULL,
                    `headline` TEXT NOT NULL,
                    `contentText` TEXT NOT NULL,
                    `extraJson` TEXT NOT NULL,
                    `companionName` TEXT NOT NULL,
                    `createdAt` TEXT NOT NULL,
                    `updatedAt` TEXT NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_ai_photo_plays_attachmentUuid_playMode` " +
                    "ON `ai_photo_plays` (`attachmentUuid`, `playMode`)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_ai_photo_plays_logUuid` " +
                    "ON `ai_photo_plays` (`logUuid`)"
            )
        }
    }

    val MIGRATION_22_23 = object : Migration(22, 23) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 无损扩列补齐真实生效/抽中文学风格模板快照四元组（含一句话特色，永久留痕）
            db.execSQL("ALTER TABLE `ai_feedbacks` ADD COLUMN `templateId` INTEGER")
            db.execSQL("ALTER TABLE `ai_feedbacks` ADD COLUMN `templateName` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `ai_feedbacks` ADD COLUMN `templateBadge` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `ai_feedbacks` ADD COLUMN `templateIntro` TEXT NOT NULL DEFAULT ''")

            db.execSQL("ALTER TABLE `ai_photo_plays` ADD COLUMN `templateId` INTEGER")
            db.execSQL("ALTER TABLE `ai_photo_plays` ADD COLUMN `templateName` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `ai_photo_plays` ADD COLUMN `templateBadge` TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE `ai_photo_plays` ADD COLUMN `templateIntro` TEXT NOT NULL DEFAULT ''")
        }
    }

    val MIGRATION_23_24 = object : Migration(23, 24) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // 无损扩列补齐单图单花样独立风格偏好与看图互动通知直达字段
            db.execSQL("ALTER TABLE `ai_photo_plays` ADD COLUMN `preferredTemplateMode` TEXT NOT NULL DEFAULT 'random'")
            db.execSQL("ALTER TABLE `ai_photo_plays` ADD COLUMN `preferredTemplateId` INTEGER")

            db.execSQL("ALTER TABLE `ai_notifications` ADD COLUMN `notifType` TEXT NOT NULL DEFAULT 'diary_feedback'")
            db.execSQL("ALTER TABLE `ai_notifications` ADD COLUMN `attachmentUuid` TEXT")
            db.execSQL("ALTER TABLE `ai_notifications` ADD COLUMN `playMode` TEXT")
        }
    }
}

