# Orivane progress
- Completed: Stages 1 and 2; Steps 3.1 and 3.2 written
- Current: Stage 3, Step 3.3 (chat connected to models)
- Created: ChatEngine.kt
- Modified: ChatScreen.kt, MainActivity.kt
- Untested: everything that runs a model (loading, replies, Stop, Unload)
- Memory length: CONTEXT_TOKENS = 4096 in ChatEngine.kt; old messages are left out automatically
- Qwen 3.5 prompt format (empty think block) is a best guess
- Not implemented: setup wizard, studios, token counter (user does not want one)
- Next: Stage 4 (setup wizard and permissions)
