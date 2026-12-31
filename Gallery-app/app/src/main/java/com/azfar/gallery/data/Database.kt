package com.azfar.gallery.data

import androidx.room.*
import com.azfar.gallery.domain.MediaIndex
import com.azfar.gallery.domain.MediaKind
import com.azfar.gallery.domain.MediaRecord
import com.azfar.gallery.domain.VolumeState
import kotlinx.coroutines.flow.Flow

/** The composite primary key is the uniqueness constraint: one row per volume + MediaStore ID. */
@Entity(
    tableName = "media",
    primaryKeys = ["volumeName", "mediaStoreId"],
    indices = [Index("volumeName", "relativePath", "dateModified")],
)
data class MediaEntity(
    val volumeName: String,
    val mediaStoreId: Long,
    val kind: Int,
    val contentUri: String,
    val displayName: String,
    val relativePath: String,
    val mimeType: String,
    val dateAdded: Long,
    val dateModified: Long,
    val size: Long,
    val generationModified: Long?,
    val visible: Boolean,
)

@Entity(tableName = "sync_state")
data class SyncStateEntity(
    @PrimaryKey val volumeName: String,
    val version: String,
    val generation: Long?,
    val lastSync: Long,
)

data class FolderRow(
    val volumeName: String,
    val relativePath: String,
    val itemCount: Int,
    val coverUri: String,
    val coverModified: Long,
    val size: Long,
)

@Dao
interface MediaDao {
    @Transaction
    @Query(
        """
        SELECT m.volumeName AS volumeName, m.relativePath AS relativePath,
               COUNT(*) AS itemCount, MAX(m.dateModified) AS coverModified, SUM(m.size) AS size,
               (SELECT c.contentUri FROM media c
                 WHERE c.volumeName = m.volumeName AND c.relativePath = m.relativePath
                   AND c.visible = 1 AND c.kind IN (:kinds)
                 ORDER BY c.dateModified DESC, c.mediaStoreId DESC LIMIT 1) AS coverUri
          FROM media m
         WHERE m.visible = 1 AND m.kind IN (:kinds)
         GROUP BY m.volumeName, m.relativePath
        """
    )
    fun folders(kinds: List<Int>): Flow<List<FolderRow>>

    @Transaction
    @Query("SELECT * FROM media WHERE visible = 1 ORDER BY dateModified DESC, mediaStoreId DESC")
    fun all(): Flow<List<MediaEntity>>

    @Upsert suspend fun upsert(rows: List<MediaEntity>)

    @Transaction
    @Query("SELECT mediaStoreId FROM media WHERE volumeName = :volume AND kind = :kind")
    suspend fun ids(volume: String, kind: Int): List<Long>

    @Transaction
    @Query("SELECT mediaStoreId FROM media WHERE volumeName = :volume AND kind = :kind AND visible = 1")
    suspend fun visibleIds(volume: String, kind: Int): List<Long>

    @Query("DELETE FROM media WHERE volumeName = :volume AND mediaStoreId IN (:ids)")
    suspend fun delete(volume: String, ids: List<Long>)

    @Query("UPDATE media SET visible = 0 WHERE volumeName = :volume AND mediaStoreId IN (:ids)")
    suspend fun hide(volume: String, ids: List<Long>)

    @Query("SELECT volumeName FROM media UNION SELECT volumeName FROM sync_state")
    suspend fun knownVolumes(): List<String>

    @Query("SELECT * FROM sync_state WHERE volumeName = :volume")
    suspend fun state(volume: String): SyncStateEntity?

    @Upsert suspend fun saveState(state: SyncStateEntity)

    @Query("DELETE FROM sync_state WHERE volumeName = :volume")
    suspend fun clearState(volume: String)
}

@Database(entities = [MediaEntity::class, SyncStateEntity::class], version = 1, exportSchema = true)
abstract class GalleryDatabase : RoomDatabase() {
    abstract fun dao(): MediaDao
}

private const val CHUNK = 500 // stays under SQLite's bound-variable limit

class RoomMediaIndex(private val dao: MediaDao) : MediaIndex {
    override suspend fun knownVolumes() = dao.knownVolumes().toSet()
    override suspend fun state(volume: String) =
        dao.state(volume)?.let { VolumeState(it.version, it.generation) }
    override suspend fun saveState(volume: String, state: VolumeState) =
        dao.saveState(SyncStateEntity(volume, state.version, state.generation, System.currentTimeMillis()))
    override suspend fun clearState(volume: String) = dao.clearState(volume)

    override suspend fun upsert(records: List<MediaRecord>) = dao.upsert(records.map {
        MediaEntity(
            it.volumeName, it.mediaStoreId, it.kind.ordinal, it.contentUri, it.displayName,
            it.relativePath, it.mimeType, it.dateAdded, it.dateModified, it.size,
            it.generationModified, visible = true,
        )
    })

    override suspend fun ids(volume: String, kind: MediaKind) = dao.ids(volume, kind.ordinal).toHashSet()
    override suspend fun visibleIds(volume: String, kind: MediaKind) =
        dao.visibleIds(volume, kind.ordinal).toHashSet()

    override suspend fun delete(volume: String, ids: Collection<Long>) {
        ids.chunked(CHUNK).forEach { dao.delete(volume, it) }
    }

    override suspend fun hide(volume: String, ids: Collection<Long>) {
        ids.chunked(CHUNK).forEach { dao.hide(volume, it) }
    }
}
