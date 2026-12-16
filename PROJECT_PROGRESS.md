# Orivane progress
- Completed: Stages 1-4; Steps 5.1-5.5; chat features; account, themes, settings, crash report; Orivane Code layout
- Current: Step 5.6 (terminal)
- Created: Terminal.kt
- Modified: CodeStudioScreen.kt (terminal panel/tab; all four tabs on narrow screens stay alive, fixing lost unsaved edits)
- Untested: all of this; Kotlin not compile-checked
- Terminal: built-in commands only (ls cd pwd cat wc find grep mkdir touch cp mv rm echo clear run); run executes JavaScript in a hidden WebView (no network, 2.5 s); no Python/Java/C++
- Not done yet: editor tabs (needs CodeEditor.kt changes), image attachments (needs a vision model), web search via browser, auto-apply switch for the coding agent, ZIP export, GitHub, light theme
- Next: pick one of: editor tabs, web search, ZIP export + GitHub
