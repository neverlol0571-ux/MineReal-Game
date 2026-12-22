# Agent file protocol

The local model may return project edits only through explicit FILE / END_FILE markers. AgentFileBlockParser validates blocks before filesystem access, rejecting absolute paths, traversal segments, duplicate paths, malformed blocks and blocks beyond the configured file limit. AgentWorkspaceExecutor delegates accepted writes to ProjectWorkspaceTools, which applies project-root and extension restrictions.

This is input validation and filesystem confinement, not a hostile-code sandbox. Generated source is not executed by the task runner. File writes are currently applied individually; a batch is not an all-or-nothing transaction.
