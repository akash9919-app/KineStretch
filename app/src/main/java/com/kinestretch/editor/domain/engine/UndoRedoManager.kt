package com.kinestretch.editor.domain.engine

import com.kinestretch.editor.domain.model.TimelineProject

class UndoRedoManager(
    private val maxHistorySize: Int = 50
) {
    private val undoStack = ArrayDeque<TimelineProject>()
    private val redoStack = ArrayDeque<TimelineProject>()
    private var pendingTransactionSnapshot: TimelineProject? = null

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun pushSnapshot(beforeState: TimelineProject) {
        if (undoStack.lastOrNull() == beforeState) return
        undoStack.addLast(beforeState)
        if (undoStack.size > maxHistorySize) {
            undoStack.removeFirst()
        }
        redoStack.clear()
    }

    fun beginTransaction(beforeState: TimelineProject) {
        if (pendingTransactionSnapshot == null) {
            pendingTransactionSnapshot = beforeState
        }
    }

    fun commitTransaction(afterState: TimelineProject) {
        val snapshot = pendingTransactionSnapshot ?: return
        pendingTransactionSnapshot = null
        if (snapshot != afterState) {
            pushSnapshot(snapshot)
        }
    }

    fun undo(currentState: TimelineProject): TimelineProject? {
        pendingTransactionSnapshot = null
        if (undoStack.isEmpty()) return null
        val previous = undoStack.removeLast()
        redoStack.addLast(currentState)
        return previous
    }

    fun redo(currentState: TimelineProject): TimelineProject? {
        pendingTransactionSnapshot = null
        if (redoStack.isEmpty()) return null
        val next = redoStack.removeLast()
        undoStack.addLast(currentState)
        return next
    }

    fun clear() {
        undoStack.clear()
        redoStack.clear()
        pendingTransactionSnapshot = null
    }
}
