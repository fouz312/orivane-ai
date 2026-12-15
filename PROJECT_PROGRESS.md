# Orivane progress
- Completed: Stages 1 and 2; Step 3.1 (model manager) written
- Current: Stage 3, Step 3.2 (llama.cpp engine)
- Created: cpp/CMakeLists.txt, cpp/orivane_llama.cpp, LlamaEngine.kt
- Modified: app/build.gradle.kts
- Checked: C++ passes a syntax check against llama.cpp b13326 (not linked, not run)
- Untested: Android native build on GitHub, loading models, replies
- Not implemented: connecting chat to the engine (Step 3.3), setup wizard, studios
- Next: Step 3.3 (load a model, chat prompt format, replies)
