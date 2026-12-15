# Orivane progress
- Completed: Stages 1-4; Steps 5.1-5.5 written; bug fixes; sidebar layout + auto-download (build green)
- Current: chat compression and file attachments (added before Step 5.6)
- Modified: ChatEngine.kt, ChatScreen.kt
- Untested: everything on a device; Kotlin not compile-checked
- Compression: summary of old messages kept in app preferences ("summaries"), not in the database; not deleted when a chat is deleted
- Attachments: text files only, first 4,000 characters, one file per message; stored inside the message text
- Agent (Agent.kt) calls LlamaEngine directly and is unaffected
- Not implemented: PDFs/images as attachments, terminal, tabs, code formatting, ZIP, GitHub, Voice Dubbing, Movie Studio
- Next: Step 5.6 (restricted terminal)
