# RC51-A bounded comic image transport

Source-owned response consumers previously established response.use only inside withContext(IO), risking an unclosed response if cancellation prevented entry into the IO block. Both readers now establish ownership before that dispatcher switch and share a bounded stream reader. The declared positive length and existing JPEG/PNG, URL, and raster checks remain. Actual bytes are checked before each output write, and truncated bodies are rejected. Cancellation is checked between reads; a blocking read still depends on transport timeouts. This does not resolve response acquisition races in extension repositories or add MIME formats or retries.

Three Android instrumentation tests cover cancellation before dispatch, excess bytes, and truncation with tracked response closure. The existing CI suite includes this class. No live source or device evidence claimed; full CI remains required.
