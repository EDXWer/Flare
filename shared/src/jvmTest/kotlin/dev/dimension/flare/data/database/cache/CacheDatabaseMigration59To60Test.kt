package dev.dimension.flare.data.database.cache

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import dev.dimension.flare.data.database.adapter.AccountTypeConverter
import dev.dimension.flare.data.database.adapter.MicroBlogKeyConverter
import dev.dimension.flare.data.database.buildCacheDatabase
import dev.dimension.flare.data.database.cache.model.DbSearchProfileHistory
import dev.dimension.flare.data.database.cache.model.DbStatus
import dev.dimension.flare.data.database.cache.model.DbStatusContent
import dev.dimension.flare.data.database.cache.model.DbUser
import dev.dimension.flare.data.model.ProxyRef
import dev.dimension.flare.model.AccountType
import dev.dimension.flare.model.DbAccountType
import dev.dimension.flare.model.MicroBlogKey
import dev.dimension.flare.ui.model.createSampleStatus
import dev.dimension.flare.ui.model.createSampleUser
import dev.dimension.flare.ui.model.withProxy
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class CacheDatabaseMigration59To60Test {
    @Test
    fun migratesV59ToV60PreservingExistingRowsAndEnablingSearchProfileHistory() =
        runTest {
            val databasePath = Files.createTempFile("flare-cache-v59-to-v60", ".db")
            val path = databasePath.toAbsolutePath().toString()
            val owner = AccountType.Specific(MicroBlogKey("viewer", "example.social"))
            val userKey = MicroBlogKey("existing-user", "example.social")
            val statusKey = MicroBlogKey("existing-status", "example.social")
            val existingProfile =
                createSampleUser()
                    .let { base ->
                        base.copy(
                            key = userKey,
                            handle = base.handle.copy(raw = "existing", host = "example.social"),
                        )
                    }.withProxy(ProxyRef.Unbound)
            val existingUser =
                DbUser(
                    userKey = userKey,
                    name = "Existing User",
                    canonicalHandle = "existing@example.social",
                    host = "example.social",
                    content = existingProfile,
                )
            val existingPost = createSampleStatus(existingProfile).copy(statusKey = statusKey, accountType = owner)
            val existingStatus =
                DbStatus(
                    statusKey = statusKey,
                    accountType = owner,
                    content = existingPost,
                    renderHash = existingPost.renderHash,
                    text = "Preserved post",
                )
            val keyConverter = MicroBlogKeyConverter()
            val accountTypeConverter = AccountTypeConverter()

            try {
                BundledSQLiteDriver().open(path).use { connection ->
                    createV59Schema(connection)
                    connection
                        .prepare(
                            "INSERT INTO DbUser (userKey, name, canonicalHandle, host, content) VALUES (?, ?, ?, ?, ?)",
                        ).use { statement ->
                            statement.bindText(1, keyConverter.fromEnum(existingUser.userKey))
                            statement.bindText(2, existingUser.name)
                            statement.bindText(3, existingUser.canonicalHandle)
                            statement.bindText(4, existingUser.host)
                            statement.bindBlob(5, accountTypeConverter.fromUiProfile(existingUser.content))
                            statement.step()
                        }
                    connection
                        .prepare(
                            "INSERT INTO DbStatus (statusKey, accountType, content, contentFingerprint, renderHash, text, id) " +
                                "VALUES (?, ?, ?, ?, ?, ?, ?)",
                        ).use { statement ->
                            statement.bindText(1, keyConverter.fromEnum(existingStatus.statusKey))
                            statement.bindText(2, accountTypeConverter.fromEnum(existingStatus.accountType))
                            statement.bindBlob(3, DbStatusContent.bytes(existingStatus.storedContent))
                            statement.bindLong(4, existingStatus.contentFingerprint)
                            statement.bindLong(5, existingStatus.renderHash.toLong())
                            statement.bindText(6, existingStatus.text!!)
                            statement.bindText(7, existingStatus.id)
                            statement.step()
                        }
                    connection.execSQL("PRAGMA user_version = 59")
                }

                val migrated = buildCacheDatabase(Room.databaseBuilder<CacheDatabase>(name = path))
                try {
                    val preservedUser = migrated.userDao().getByKey(userKey)
                    assertNotNull(preservedUser)
                    assertEquals(existingUser.name, preservedUser.name)
                    assertEquals(existingUser.userKey, preservedUser.userKey)

                    val preservedStatus = migrated.statusDao().getSync(statusKey, owner as DbAccountType)
                    assertNotNull(preservedStatus)
                    assertEquals(existingStatus.text, preservedStatus.text)
                    assertEquals(existingStatus.statusKey, preservedStatus.statusKey)

                    val entry =
                        DbSearchProfileHistory(
                            accountType = owner as DbAccountType,
                            userKey = userKey,
                            profile = existingProfile,
                            searchedAt = 1_234L,
                        )
                    migrated.searchProfileHistoryDao().upsert(entry)
                    val rows = migrated.searchProfileHistoryDao().observeByAccountType(owner as DbAccountType, 20).first()
                    assertEquals(1, rows.size)
                    assertEquals(userKey, rows.single().userKey)
                    assertEquals(1_234L, rows.single().searchedAt)
                    assertEquals(existingProfile.handle, rows.single().profile.handle)
                } finally {
                    migrated.close()
                }

                BundledSQLiteDriver().open(path).use { connection ->
                    connection.prepare("PRAGMA user_version").use { statement ->
                        assertEquals(true, statement.step())
                        assertEquals(60L, statement.getLong(0))
                    }
                }
            } finally {
                Files.deleteIfExists(databasePath)
                Files.deleteIfExists(databasePath.resolveSibling("${databasePath.fileName}-wal"))
                Files.deleteIfExists(databasePath.resolveSibling("${databasePath.fileName}-shm"))
            }
        }

    private fun createV59Schema(connection: androidx.sqlite.SQLiteConnection) {
        connection.execSQL("CREATE TABLE IF NOT EXISTS `DbEmoji` (`host` TEXT NOT NULL, `content` BLOB NOT NULL, PRIMARY KEY(`host`))")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `status_reference` (" +
                "`referenceType` TEXT NOT NULL, `statusId` TEXT NOT NULL, `referenceStatusId` TEXT NOT NULL, `referenceOrder` INTEGER NOT NULL, " +
                "PRIMARY KEY(`statusId`, `referenceType`, `referenceStatusId`))",
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_status_reference_referenceStatusId_statusId` ON `status_reference` (`referenceStatusId`, `statusId`)",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbStatus` (" +
                "`statusKey` TEXT NOT NULL, `accountType` TEXT NOT NULL, `content` BLOB NOT NULL, `contentFingerprint` INTEGER NOT NULL, " +
                "`renderHash` INTEGER NOT NULL, `text` TEXT, `id` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_DbStatus_statusKey_accountType` ON `DbStatus` (`statusKey`, `accountType`)",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbUser` (" +
                "`userKey` TEXT NOT NULL, `name` TEXT NOT NULL, `canonicalHandle` TEXT NOT NULL, `host` TEXT NOT NULL, `content` BLOB NOT NULL, " +
                "PRIMARY KEY(`userKey`))",
        )
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_DbUser_canonicalHandle_host` ON `DbUser` (`canonicalHandle`, `host`)",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbPagingTimeline` (" +
                "`pagingKey` TEXT NOT NULL, `statusId` TEXT NOT NULL, `sortId` INTEGER NOT NULL, `isGap` INTEGER NOT NULL, " +
                "`message` BLOB, `messageRenderHash` INTEGER, `semanticReferenceSignature` TEXT NOT NULL, " +
                "`presentationReferenceSignature` TEXT NOT NULL, `contentRevision` INTEGER NOT NULL, `notificationKey` TEXT, " +
                "`replyPreview` BLOB, `_id` TEXT NOT NULL, PRIMARY KEY(`_id`))",
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_DbPagingTimeline_statusId_pagingKey` ON `DbPagingTimeline` (`statusId`, `pagingKey`)",
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_DbPagingTimeline_pagingKey_sortId` ON `DbPagingTimeline` (`pagingKey`, `sortId`)",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `timeline_item_presentation_reference` (" +
                "`pagingKey` TEXT NOT NULL, `timelineId` TEXT NOT NULL, `referenceStatusId` TEXT NOT NULL, " +
                "`presentationType` TEXT NOT NULL, `referenceOrder` INTEGER NOT NULL, " +
                "PRIMARY KEY(`pagingKey`, `timelineId`, `presentationType`, `referenceStatusId`))",
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_timeline_item_presentation_reference_referenceStatusId_pagingKey_timelineId` " +
                "ON `timeline_item_presentation_reference` (`referenceStatusId`, `pagingKey`, `timelineId`)",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbMessageRoom` (`roomKey` TEXT NOT NULL, `platformId` TEXT NOT NULL, `messageKey` TEXT, PRIMARY KEY(`roomKey`))",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbMessageItem` (" +
                "`messageKey` TEXT NOT NULL, `roomKey` TEXT NOT NULL, `userKey` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, " +
                "`content` BLOB NOT NULL, `showSender` INTEGER NOT NULL, `isLocal` INTEGER NOT NULL, `remoteCursor` TEXT, PRIMARY KEY(`messageKey`))",
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_DbMessageItem_roomKey_timestamp` ON `DbMessageItem` (`roomKey`, `timestamp`)",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbDirectMessageTimeline` (" +
                "`accountType` TEXT NOT NULL, `roomKey` TEXT NOT NULL, `sortId` INTEGER NOT NULL, `unreadCount` INTEGER NOT NULL, " +
                "`content` BLOB NOT NULL, `_id` TEXT NOT NULL, PRIMARY KEY(`_id`))",
        )
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_DbDirectMessageTimeline_accountType_roomKey` ON `DbDirectMessageTimeline` (`accountType`, `roomKey`)",
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_DbDirectMessageTimeline_accountType_sortId` ON `DbDirectMessageTimeline` (`accountType`, `sortId`)",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbMessageRoomReference` (`roomKey` TEXT NOT NULL, `userKey` TEXT NOT NULL, `_id` TEXT NOT NULL, PRIMARY KEY(`_id`))",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_DbMessageRoomReference_roomKey` ON `DbMessageRoomReference` (`roomKey`)")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbUserHistory` (`userKey` TEXT NOT NULL, `accountType` TEXT NOT NULL, `lastVisit` INTEGER NOT NULL, `_id` TEXT NOT NULL, PRIMARY KEY(`_id`))",
        )
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_DbUserHistory_userKey_accountType` ON `DbUserHistory` (`userKey`, `accountType`)",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_DbUserHistory_lastVisit` ON `DbUserHistory` (`lastVisit`)")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbEmojiHistory` (`accountType` TEXT NOT NULL, `shortCode` TEXT NOT NULL, `lastUse` INTEGER NOT NULL, `_id` TEXT NOT NULL, PRIMARY KEY(`_id`))",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbPagingKey` (" +
                "`pagingKey` TEXT NOT NULL, `nextKey` TEXT, `prevKey` TEXT, `generation` TEXT NOT NULL, " +
                "`revision` INTEGER NOT NULL, `sourceHeads` TEXT NOT NULL, `accountKeys` TEXT NOT NULL, PRIMARY KEY(`pagingKey`))",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbList` (`listKey` TEXT NOT NULL, `accountType` TEXT NOT NULL, `content` BLOB NOT NULL, `id` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )
        connection.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_DbList_listKey_accountType` ON `DbList` (`listKey`, `accountType`)")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbListPaging` (`accountType` TEXT NOT NULL, `pagingKey` TEXT NOT NULL, `listKey` TEXT NOT NULL, `_id` TEXT NOT NULL, PRIMARY KEY(`_id`))",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_DbListPaging_pagingKey` ON `DbListPaging` (`pagingKey`)")
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_DbListPaging_accountType_listKey_pagingKey` ON `DbListPaging` (`accountType`, `listKey`, `pagingKey`)",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbListMember` (`listKey` TEXT NOT NULL, `memberKey` TEXT NOT NULL, `id` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_DbListMember_memberKey` ON `DbListMember` (`memberKey`)")
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_DbListMember_listKey_memberKey` ON `DbListMember` (`listKey`, `memberKey`)",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbUserRelation` (`accountType` TEXT NOT NULL, `userKey` TEXT NOT NULL, `relation` BLOB NOT NULL, PRIMARY KEY(`accountType`, `userKey`))",
        )
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_DbUserRelation_accountType_userKey` ON `DbUserRelation` (`accountType`, `userKey`)",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbProfileTabs` (`accountType` TEXT NOT NULL, `userKey` TEXT NOT NULL, `tabsJson` TEXT NOT NULL, PRIMARY KEY(`accountType`, `userKey`))",
        )
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_DbProfileTabs_accountType_userKey` ON `DbProfileTabs` (`accountType`, `userKey`)",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbTranslation` (" +
                "`entityType` TEXT NOT NULL, `entityKey` TEXT NOT NULL, `targetLanguage` TEXT NOT NULL, `sourceHash` TEXT NOT NULL, " +
                "`status` TEXT NOT NULL, `displayMode` TEXT NOT NULL, `payload` TEXT, `statusReason` TEXT, `attemptCount` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, `id` TEXT NOT NULL, PRIMARY KEY(`id`))",
        )
        connection.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_DbTranslation_entityType_entityKey_targetLanguage` ON `DbTranslation` (`entityType`, `entityKey`, `targetLanguage`)",
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_DbTranslation_entityType_entityKey` ON `DbTranslation` (`entityType`, `entityKey`)",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_DbTranslation_status` ON `DbTranslation` (`status`)")
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_DbTranslation_targetLanguage` ON `DbTranslation` (`targetLanguage`)")
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbPluginPostWidget` (" +
                "`postEntityKey` TEXT NOT NULL, `pluginId` TEXT NOT NULL, `pluginCacheKey` TEXT NOT NULL, `sourceHash` TEXT NOT NULL, " +
                "`cardsJson` TEXT NOT NULL, `createdAtMillis` INTEGER NOT NULL, `expiresAtMillis` INTEGER, " +
                "PRIMARY KEY(`postEntityKey`, `pluginId`))",
        )
        connection.execSQL("CREATE INDEX IF NOT EXISTS `index_DbPluginPostWidget_pluginId` ON `DbPluginPostWidget` (`pluginId`)")
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_DbPluginPostWidget_expiresAtMillis` ON `DbPluginPostWidget` (`expiresAtMillis`)",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbMangaState` (" +
                "`accountType` TEXT NOT NULL, `mangaKey` TEXT NOT NULL, `lastChapterId` TEXT, `lastPageIndex` INTEGER NOT NULL, " +
                "`lastReadAt` INTEGER NOT NULL, `readerModeOverride` TEXT, `chapterSortDescending` INTEGER NOT NULL, " +
                "PRIMARY KEY(`accountType`, `mangaKey`))",
        )
        connection.execSQL(
            "CREATE TABLE IF NOT EXISTS `DbMangaChapterProgress` (" +
                "`accountType` TEXT NOT NULL, `mangaKey` TEXT NOT NULL, `chapterId` TEXT NOT NULL, `lastPageIndex` INTEGER NOT NULL, " +
                "`pageCount` INTEGER NOT NULL, `isCompleted` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`accountType`, `mangaKey`, `chapterId`))",
        )
        connection.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_DbMangaChapterProgress_accountType_mangaKey` ON `DbMangaChapterProgress` (`accountType`, `mangaKey`)",
        )
        connection.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY,identity_hash TEXT)")
        connection.execSQL(
            "INSERT OR REPLACE INTO room_master_table (id,identity_hash) VALUES(42, '494171c213a904df1da9f0cb367c51b6')",
        )
    }
}
