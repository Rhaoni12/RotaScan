package br.com.rmax9k.rotascan.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "packages")
data class PackageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val street: String,
    val number: String,
    val complement: String,
    val neighborhood: String,
    val city: String,
    val state: String,
    val postalCode: String,
    val recipientName: String,
    val packageCode: String,
    val packageCount: Int = 1,
    val isValidated: Boolean = false,
    val validationSource: String = "OCR",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "cep_cache")
data class CepCacheEntity(
    @PrimaryKey val cep: String,
    val street: String,
    val neighborhood: String,
    val city: String,
    val state: String,
    val updatedAt: Long = System.currentTimeMillis()
)
