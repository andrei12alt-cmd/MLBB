package com.projectmei.meihub.models

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "heroes")
data class Hero(
    @PrimaryKey val id: String,
    val name: String,
    val roles: String,
    val specializations: String = "",
    val damageType: String = "Mixed",
    val crowdControl: Int = 1,
    val mobility: Int = 1,
    val durability: Int = 1,
    val sustain: Int = 1,
    val lanes: String = "",
    val counters: String = "",
    val synergies: String = "",
    val portraitUrl: String = ""
) {
    fun tokens(value: String) = value.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() }
}
