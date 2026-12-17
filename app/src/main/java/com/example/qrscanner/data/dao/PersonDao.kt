package com.example.qrscanner.data.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.qrscanner.data.entity.PersonEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface PersonDao {
    @Query("SELECT * FROM persons ORDER BY registrationDate DESC")
    fun observeAllPeople(): Flow<List<PersonEntity>>

    @Query("SELECT COUNT(*) FROM persons")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM persons WHERE id = :id LIMIT 1")
    fun observePersonById(id: Long): Flow<PersonEntity?>

    @Query("SELECT * FROM persons ORDER BY registrationDate DESC")
    suspend fun getAllPeopleOnce(): List<PersonEntity>

    @Query("SELECT * FROM persons WHERE uniqueIdentifier = :uniqueIdentifier LIMIT 1")
    suspend fun findByUniqueIdentifier(uniqueIdentifier: String): PersonEntity?

    @Query("SELECT * FROM persons WHERE qrCodeContent = :qrContent LIMIT 1")
    suspend fun findByQrContent(qrContent: String): PersonEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(person: PersonEntity): Long

    @Update
    suspend fun update(person: PersonEntity)

    @Delete
    suspend fun delete(person: PersonEntity)

    @Query("DELETE FROM persons WHERE id = :id")
    suspend fun deleteById(id: Long)
}
