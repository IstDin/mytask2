package ru.example.mytasks.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "tasks")
data class TaskEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val description: String = "",
    val progress: Int = 0,
    val archived: Boolean = false,
    val completedAt: Long? = null,
    val subTasksJson: String = "[]"
)
