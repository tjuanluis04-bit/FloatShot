# FloatShot — reglas de R8/ProGuard para el build release.
# La app no usa reflexión propia; los plugins de AndroidX/Compose traen sus reglas.

# Conserva los nombres de archivo y línea para stack traces legibles.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
