package br.com.rmax9k.rotascan.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface PackageDao {
    @Query("SELECT * FROM packages ORDER BY createdAt DESC")
    fun getAllFlow(): Flow<List<PackageEntity>>

    @Query("SELECT * FROM packages ORDER BY createdAt ASC")
    suspend fun getAllSync(): List<PackageEntity>

    @Query("SELECT COALESCE(SUM(packageCount), 0) FROM packages")
    fun getCountFlow(): Flow<Int>

    @Query("SELECT * FROM packages WHERE isValidated = 0 AND postalCode != ''")
    suspend fun getPendingValidation(): List<PackageEntity>

    @Query("""
        SELECT * FROM packages
        WHERE LOWER(TRIM(street)) = LOWER(TRIM(:street))
          AND LOWER(TRIM(number)) = LOWER(TRIM(:number))
          AND LOWER(TRIM(recipientName)) = LOWER(TRIM(:recipientName))
        LIMIT 1
    """)
    suspend fun findDuplicate(street: String, number: String, recipientName: String): PackageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(pkg: PackageEntity): Long

    @Update
    suspend fun update(pkg: PackageEntity)

    @Delete
    suspend fun delete(pkg: PackageEntity)

    @Query("DELETE FROM packages")
    suspend fun deleteAll()
}

@Dao
interface CepCacheDao {
    @Query("SELECT * FROM cep_cache WHERE cep = :cleanCep LIMIT 1")
    suspend fun findByCep(cleanCep: String): CepCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(cep: CepCacheEntity)
}
