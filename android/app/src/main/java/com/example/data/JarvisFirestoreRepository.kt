package com.example.data

import android.content.Context
import com.example.R
import com.example.firebase.OperationType
import com.example.firebase.handleFirestoreError
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class JarvisFirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        run {
            val appCtx = context.applicationContext
            val resId = appCtx.resources.getIdentifier("firestore_database_id", "string", appCtx.packageName)
            val dbId = if (resId != 0) appCtx.getString(resId) else "(default)"
            FirebaseFirestore.getInstance(dbId)
        }
    )

    private fun requireUserId(expectedUid: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        if (expectedUid != null) {
            check(uid == expectedUid) { "Signed-in user changed; refusing cross-user access." }
        }
        return uid
    }

    // --- MESSAGES ---

    fun observeMessages(userId: String): Flow<List<JarvisMessage>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/messages"
        emitAll(
            db.collection("users").document(uid).collection("messages")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .limitToLast(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        JarvisMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    suspend fun addMessage(
        userId: String,
        role: MessageRole,
        text: String,
        actionTag: String? = null,
        actionSummary: String? = null,
        hasImage: Boolean = false
    ): Result<Unit> {
        val sanitizedText = text.trim().take(6000)
        if (sanitizedText.isEmpty()) {
            return Result.failure(IllegalArgumentException("Message text cannot be blank."))
        }
        var path = "users/$userId/messages"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid).collection("messages").document()
            path = docRef.path
            val payload: Map<String, Any> = mapOf(
                "userId" to uid,
                "role" to role.name,
                "text" to sanitizedText,
                "actionTag" to actionTag?.trim()?.take(64)?.ifEmpty { null },
                "actionSummary" to actionSummary?.trim()?.take(240)?.ifEmpty { null },
                "hasImage" to hasImage,
                "createdAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }

            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun clearConversation(userId: String): Result<Unit> {
        val path = "users/$userId/messages"
        return try {
            val uid = requireUserId(userId)
            val snapshot = db.collection("users").document(uid).collection("messages").get().await()
            val docs = snapshot.documents
            for (chunk in docs.chunked(400)) {
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- TASKS / DIRECTIVES ---

    fun observeTasks(userId: String): Flow<List<JarvisTask>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/tasks"
        emitAll(
            db.collection("users").document(uid).collection("tasks")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        JarvisTask::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    suspend fun addTask(
        userId: String,
        title: String,
        priority: TaskPriority = TaskPriority.NORMAL,
        dueLabel: String? = null
    ): Result<String> {
        val cleanTitle = title.trim().take(200)
        if (cleanTitle.isEmpty()) {
            return Result.failure(IllegalArgumentException("Directive title cannot be empty."))
        }
        var path = "users/$userId/tasks"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid).collection("tasks").document()
            path = docRef.path
            val payload: Map<String, Any> = mapOf(
                "userId" to uid,
                "title" to cleanTitle,
                "priority" to priority.name,
                "dueLabel" to dueLabel?.trim()?.take(80)?.ifEmpty { null },
                "completed" to false,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            ).filterValues { it != null }.mapValues { it.value!! }

            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun toggleTaskCompleted(
        userId: String,
        taskId: String,
        completed: Boolean
    ): Result<Unit> {
        val path = "users/$userId/tasks/$taskId"
        return try {
            val uid = requireUserId(userId)
            require(taskId.isNotBlank()) { "Task ID cannot be blank." }
            db.collection("users").document(uid).collection("tasks").document(taskId)
                .update(
                    mapOf(
                        "completed" to completed,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteTask(userId: String, taskId: String): Result<Unit> {
        val path = "users/$userId/tasks/$taskId"
        return try {
            val uid = requireUserId(userId)
            require(taskId.isNotBlank()) { "Task ID cannot be blank." }
            db.collection("users").document(uid).collection("tasks").document(taskId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- NOTES / DOSSIERS ---

    fun observeNotes(userId: String): Flow<List<JarvisNote>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/notes"
        emitAll(
            db.collection("users").document(uid).collection("notes")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        JarvisNote::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.LIST, path)
                    throw error
                }
        )
    }

    suspend fun addNote(
        userId: String,
        title: String,
        body: String,
        category: NoteCategory = NoteCategory.INTEL
    ): Result<String> {
        val cleanTitle = title.trim().take(160)
        val cleanBody = body.trim().take(4000)
        if (cleanTitle.isEmpty() || cleanBody.isEmpty()) {
            return Result.failure(IllegalArgumentException("Note title and content are required."))
        }
        var path = "users/$userId/notes"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid).collection("notes").document()
            path = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "title" to cleanTitle,
                "body" to cleanBody,
                "category" to category.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteNote(userId: String, noteId: String): Result<Unit> {
        val path = "users/$userId/notes/$noteId"
        return try {
            val uid = requireUserId(userId)
            require(noteId.isNotBlank()) { "Note ID cannot be blank." }
            db.collection("users").document(uid).collection("notes").document(noteId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- PREFERENCES ---

    fun observePreferences(userId: String): Flow<JarvisPreferences> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/profile/preferences"
        emitAll(
            db.collection("users").document(uid)
                .collection("profile").document("preferences")
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            JarvisPreferences::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        ) ?: JarvisPreferences(userId = uid)
                    } else {
                        JarvisPreferences(userId = uid)
                    }
                }
                .catch { error ->
                    logStreamErrorIfActive(error, uid, OperationType.GET, path)
                    throw error
                }
        )
    }

    suspend fun savePreferences(
        userId: String,
        continuousConversation: Boolean,
        sentinelEnabled: Boolean,
        witLevel: WitLevel,
        speechRate: Float,
        speechPitch: Float
    ): Result<Unit> {
        val safeRate = speechRate.coerceIn(0.5f, 1.6f).toDouble()
        val safePitch = speechPitch.coerceIn(0.5f, 1.5f).toDouble()
        val path = "users/$userId/profile/preferences"
        return try {
            val uid = requireUserId(userId)
            val docRef = db.collection("users").document(uid)
                .collection("profile").document("preferences")
            val existingSnap = docRef.get().await()
            if (existingSnap.exists()) {
                docRef.update(
                    mapOf(
                        "continuousConversation" to continuousConversation,
                        "sentinelEnabled" to sentinelEnabled,
                        "witLevel" to witLevel.name,
                        "speechRate" to safeRate,
                        "speechPitch" to safePitch,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "continuousConversation" to continuousConversation,
                        "sentinelEnabled" to sentinelEnabled,
                        "witLevel" to witLevel.name,
                        "speechRate" to safeRate,
                        "speechPitch" to safePitch,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private fun logStreamErrorIfActive(
        error: Throwable,
        uid: String,
        operationType: OperationType,
        path: String
    ) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) return
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
    }
}
