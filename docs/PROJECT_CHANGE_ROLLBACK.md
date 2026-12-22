# Project change rollback

Before the local agent writes any accepted file blocks, ProjectFileBackupStore captures the prior text content and existence state for each target. Snapshots are stored under the app-private minereal_workspace/rollback directory, outside the project root, and keyed by project ID and generated UUID.

The project UI exposes a history list and requires explicit confirmation before restoring a snapshot. Existing files are restored through ProjectWorkspaceTools.write; files that did not exist before the change are removed through ProjectWorkspaceTools.delete. The snapshot is retained after restore, so the same backup can be used again.

Limits: backups cover only the bounded text files in one agent response (up to 12 entries; normal agent batch is 6). A restore applies files sequentially, not as a filesystem-wide atomic transaction. This is a recovery aid, not a substitute for version control or a full project archive. Generated code is still not executed.
