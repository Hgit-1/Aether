# Interrupted Agent tools

Aether records dispatch and receipts for Pi's built-in Bash, Edit and Write tools
and registered bridge host tools. If the bridge stops before receiving a result,
the earlier operation is marked as interrupted and its outcome remains unknown.

You can send a new instruction normally. There is no verification step, approval
screen, or special command to unlock another attempt. Reopening the app does not
on its own restart a task or automatically replay a previously dispatched tool.
An explicit new instruction can run a tool again; Aether does not claim that a
mutation interrupted earlier ran once or was rolled back.

New journal entries contain the tool name and state, but not file paths, file
hashes, tool arguments, or file contents. A recovery notice describes the status
only. Existing Android permissions, workspace boundaries, and explicit controls
unrelated to interruption handling are unchanged. Standalone terminals and
arbitrary third-party Pi extension actions are not covered by this journal.

The newest paused or incomplete reply can show a **Resume** button next to
the interruption notice. It sends a short continuation instruction with the
existing chat and its recorded results; it does not retry the old API request,
rewind chat history, overwrite draft text, or attach unsent draft files. Once a
new turn has started the old reply is no longer the active Resume target.
