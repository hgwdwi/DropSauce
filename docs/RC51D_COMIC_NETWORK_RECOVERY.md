# RC51-D comic network recovery

Observe Android default-network availability without website probes. Unknown status is fail-open, known absent internet capability blocks only new network cache misses in the custom comic reader. Memory/disk/offline cache order and source authorization remain unchanged. Only an observed offline-to-online edge retries a matching current-page transient failure, once per attempt/edge. Successful pages are not reloaded. Cancelled/stale results are not published. Prefetch remains sequential and cannot automatically retry; existing offline downloads/native Mihon reader are not changed. The observer is scoped to online reader composition; Android capability is not proof of website reachability. Six JVM regression methods cover recovery decisions and offline retry suppression; Android callback and lifecycle behavior need device validation.

CI pending; no real source evidence or APK claim.
