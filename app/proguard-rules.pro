# SPDX-License-Identifier: GPL-3.0-or-later

# The bridge's functions are found by JNI under this class's name and its methods'
# names (Java_com_sitrelltech_tablettimegrapher_core_Native_*). R8's default rules
# keep a class with native methods by name too; this says so where it matters.
-keep class com.sitrelltech.tablettimegrapher.core.Native { native <methods>; }
