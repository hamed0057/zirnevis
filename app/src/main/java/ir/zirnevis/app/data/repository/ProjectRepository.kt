package ir.zirnevis.app.data.repository

import ir.zirnevis.app.data.db.CustomStyleDao
import ir.zirnevis.app.data.db.CustomStyleEntity
import ir.zirnevis.app.data.db.ProjectDao
import ir.zirnevis.app.data.db.ProjectEntity
import ir.zirnevis.app.domain.model.ProjectData
import ir.zirnevis.app.domain.model.StyleConfig
import ir.zirnevis.app.domain.model.UserCustomStyle
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

class ProjectRepository(
    private val projectDao: ProjectDao,
    private val customStyleDao: CustomStyleDao
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun observeProjects(): Flow<List<ProjectData>> {
        return projectDao.observeAll().map { entities ->
            entities.mapNotNull { decodeProject(it) }
        }
    }

    suspend fun getProject(projectId: String): ProjectData? {
        return projectDao.getById(projectId)?.let { decodeProject(it) }
    }

    suspend fun saveProject(project: ProjectData) {
        val updated = project.copy(updatedAtEpochMs = System.currentTimeMillis())
        projectDao.upsert(
            ProjectEntity(
                id = updated.id,
                title = updated.title,
                videoUri = updated.videoUri,
                durationMs = updated.durationMs,
                videoWidth = updated.videoWidth,
                videoHeight = updated.videoHeight,
                payloadJson = json.encodeToString(updated),
                updatedAtEpochMs = updated.updatedAtEpochMs
            )
        )
    }

    suspend fun deleteProject(projectId: String) {
        projectDao.deleteById(projectId)
    }

    suspend fun renameProject(projectId: String, newTitle: String) {
        val cleaned = newTitle.trim()
        if (cleaned.isEmpty()) return
        val existing = getProject(projectId) ?: return
        saveProject(existing.copy(title = cleaned))
    }

    suspend fun duplicateProject(projectId: String): ProjectData? {
        val existing = getProject(projectId) ?: return null
        val copy = existing.copy(
            id = UUID.randomUUID().toString(),
            title = "${existing.title} (کپی)",
            updatedAtEpochMs = System.currentTimeMillis()
        )
        saveProject(copy)
        return copy
    }

    fun observeCustomStyles(): Flow<List<UserCustomStyle>> {
        return customStyleDao.observeAll().map { entities ->
            entities.mapNotNull { entity ->
                try {
                    UserCustomStyle(
                        id = entity.id,
                        name = entity.name,
                        config = json.decodeFromString<StyleConfig>(entity.configJson),
                        createdAtEpochMs = entity.createdAtEpochMs
                    )
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    suspend fun saveCustomStyle(name: String, config: StyleConfig): UserCustomStyle {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val namedConfig = config.copy(customPresetName = name)
        customStyleDao.upsert(
            CustomStyleEntity(
                id = id,
                name = name,
                configJson = json.encodeToString(namedConfig),
                createdAtEpochMs = now
            )
        )
        return UserCustomStyle(id = id, name = name, config = namedConfig, createdAtEpochMs = now)
    }

    suspend fun deleteCustomStyle(styleId: String) {
        customStyleDao.deleteById(styleId)
    }

    private fun decodeProject(entity: ProjectEntity): ProjectData? {
        return try {
            json.decodeFromString<ProjectData>(entity.payloadJson)
        } catch (_: Exception) {
            null
        }
    }
}
