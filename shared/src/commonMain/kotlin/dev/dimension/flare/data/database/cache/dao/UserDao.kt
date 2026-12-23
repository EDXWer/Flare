package dev.dimension.flare.data.database.cache.dao

import androidx.paging.PagingSource
import androidx.room3.Dao
import androidx.room3.DaoReturnTypeConverters
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import dev.dimension.flare.data.database.ReaderFirstPagingSourceDaoReturnTypeConverter
import dev.dimension.flare.data.database.cache.model.DbProfileTabs
import dev.dimension.flare.data.database.cache.model.DbUser
import dev.dimension.flare.data.database.cache.model.DbUserContent
import dev.dimension.flare.data.database.cache.model.DbUserHistory
import dev.dimension.flare.data.database.cache.model.DbUserHistoryWithUser
import dev.dimension.flare.data.database.cache.model.DbUserRelation
import dev.dimension.flare.model.DbAccountType
import dev.dimension.flare.model.MicroBlogKey
import dev.dimension.flare.ui.model.UiProfile
import kotlinx.coroutines.flow.Flow

@Dao
@DaoReturnTypeConverters(ReaderFirstPagingSourceDaoReturnTypeConverter::class)
internal interface UserDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(user: DbUser)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(users: List<DbUser>)

    @Query("UPDATE DbUser SET content = :content, contentFingerprint = :contentFingerprint WHERE userKey = :userKey")
    suspend fun updateStoredContent(
        userKey: MicroBlogKey,
        content: DbUserContent,
        contentFingerprint: Long,
    )

    suspend fun update(
        userKey: MicroBlogKey,
        content: UiProfile,
    ) {
        val storedContent = DbUserContent.encode(content)
        updateStoredContent(
            userKey = userKey,
            content = storedContent,
            contentFingerprint = storedContent.fingerprint,
        )
    }

    @Query("SELECT * FROM DbUser WHERE userKey IN (:userKeys)")
    fun findByKeys(userKeys: List<MicroBlogKey>): Flow<List<DbUser>>

    @Query("SELECT * FROM DbUser WHERE userKey IN (:userKeys)")
    suspend fun getByKeys(userKeys: List<MicroBlogKey>): List<DbUser>

    @Query("SELECT * FROM DbUser WHERE userKey = :userKey")
    fun findByKey(userKey: MicroBlogKey): Flow<DbUser?>

    @Query("SELECT * FROM DbUser WHERE userKey = :userKey")
    suspend fun getByKey(userKey: MicroBlogKey): DbUser?

    @Query("SELECT * FROM DbUser WHERE canonicalHandle = :canonicalHandle AND host = :host")
    fun findByCanonicalHandleAndHost(
        canonicalHandle: String,
        host: String,
    ): Flow<DbUser?>

    @Query("SELECT * FROM DbUser WHERE canonicalHandle = :canonicalHandle AND host = :host")
    suspend fun getByCanonicalHandleAndHost(
        canonicalHandle: String,
        host: String,
    ): DbUser?

    @Query("SELECT COUNT(*) FROM DbUser")
    fun count(): Flow<Long>

    @Query("DELETE FROM DbUser")
    suspend fun clear()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHistory(data: DbUserHistory)

    @Transaction
    @Query("SELECT * FROM DbUserHistory ORDER BY lastVisit DESC")
    fun getUserHistory(): PagingSource<Int, DbUserHistoryWithUser>

    @Transaction
    @Query("SELECT * FROM DbUserHistory ORDER BY lastVisit DESC LIMIT :limit")
    suspend fun getUserHistory(limit: Int): List<DbUserHistoryWithUser>

    @Transaction
    @Query(
        "SELECT * FROM DbUser " +
            "WHERE DbUser.name like :query OR DbUser.canonicalHandle like :query",
    )
    fun searchUser(query: String): PagingSource<Int, DbUser>

    @Query(
        "SELECT * FROM DbUser " +
            "WHERE DbUser.name LIKE :query ESCAPE '\\' OR DbUser.canonicalHandle LIKE :query ESCAPE '\\' " +
            "ORDER BY DbUser.name COLLATE NOCASE " +
            "LIMIT :limit",
    )
    suspend fun searchUser(
        query: String,
        limit: Int,
    ): List<DbUser>

    @Query("DELETE FROM DbUserHistory WHERE accountType = :accountType")
    suspend fun deleteHistoryByAccountType(accountType: DbAccountType)

    @Query("DELETE FROM DbUserHistory WHERE accountType = :accountType AND userKey = :userKey")
    suspend fun deleteHistory(
        accountType: DbAccountType,
        userKey: MicroBlogKey,
    )

    @Query("SELECT * FROM DbUserRelation WHERE accountType = :accountType AND userKey = :userKey")
    fun getUserRelation(
        accountType: DbAccountType,
        userKey: MicroBlogKey,
    ): Flow<DbUserRelation?>

    @Query("SELECT * FROM DbUserRelation WHERE accountType = :accountType AND userKey = :userKey")
    suspend fun getUserRelationSync(
        accountType: DbAccountType,
        userKey: MicroBlogKey,
    ): DbUserRelation?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUserRelation(relation: DbUserRelation)

    @Query("DELETE FROM DbUserRelation WHERE accountType = :accountType AND userKey = :userKey")
    suspend fun deleteUserRelation(
        accountType: DbAccountType,
        userKey: MicroBlogKey,
    )

    @Query("DELETE FROM DbUserRelation")
    suspend fun clearUserRelations()

    @Query("DELETE FROM DbUserRelation WHERE accountType = :accountType")
    suspend fun deleteRelationsByAccountType(accountType: DbAccountType)

    @Query("SELECT * FROM DbProfileTabs WHERE accountType = :accountType AND userKey = :userKey")
    fun getProfileTabs(
        accountType: DbAccountType,
        userKey: MicroBlogKey,
    ): Flow<DbProfileTabs?>

    @Query("SELECT * FROM DbProfileTabs WHERE accountType = :accountType AND userKey = :userKey")
    suspend fun getProfileTabsSync(
        accountType: DbAccountType,
        userKey: MicroBlogKey,
    ): DbProfileTabs?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProfileTabs(profileTabs: DbProfileTabs)

    @Query("DELETE FROM DbProfileTabs WHERE accountType = :accountType AND userKey = :userKey")
    suspend fun deleteProfileTabs(
        accountType: DbAccountType,
        userKey: MicroBlogKey,
    )

    @Query("DELETE FROM DbProfileTabs WHERE accountType = :accountType")
    suspend fun deleteProfileTabsByAccountType(accountType: DbAccountType)

    @Query(
        "DELETE FROM DbUser WHERE host = :host " +
            "AND userKey NOT IN (SELECT userKey FROM DbUserHistory) " +
            "AND userKey NOT IN (SELECT userKey FROM DbUserRelation) " +
            "AND userKey NOT IN (SELECT userKey FROM DbProfileTabs) " +
            "AND userKey NOT IN (SELECT memberKey FROM DbListMember) " +
            "AND userKey NOT IN (SELECT userKey FROM DbMessageRoomReference) " +
            "AND NOT EXISTS (SELECT 1 FROM DbStatus WHERE statusKey LIKE '%@' || :host)",
    )
    suspend fun deleteOrphanedUsersByHost(host: String)

    @Query("DELETE FROM DbProfileTabs")
    suspend fun clearProfileTabs()
}
