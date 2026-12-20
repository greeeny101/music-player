# Project-specific R8 rules. Add keep rules here when a library needs them.

# Ktor (phone link page): only its desktop debugger check uses these, and Android hasn't got them.
-dontwarn java.lang.management.ManagementFactory
-dontwarn java.lang.management.RuntimeMXBean
