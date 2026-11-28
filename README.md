# Godot APK Fácil — app Android sin servidor propio

La app elige un ZIP de Godot, lo sube a un repositorio público de trabajo que pertenece a la persona usuaria, activa GitHub Actions y espera hasta que aparezca el APK. El APK se descarga desde un enlace público temporal.

## Privacidad y límites, antes de usar
- No hay backend/servidor propio. Cada persona autoriza su propia cuenta GitHub mediante OAuth Device Flow; la app no incluye una clave de acceso del creador.
- La primera conversión crea un repositorio público `godot-apk-builder` en la cuenta de esa persona. Ese repositorio permanece en su cuenta.
- El ZIP queda públicamente descargable mientras compila. El workflow borra el ZIP fuente al publicar el APK.
- El APK queda público y un job programado elimina el release cuando el APK tiene más de 10 minutos. GitHub Actions programa ejecuciones cada 5 min, así que la eliminación puede ocurrir varios minutos después.
- No subir proyectos privados, secretos, datos personales ni claves de firma. Los APK son de depuración.
- Cada usuario necesita una cuenta GitHub y debe autorizar scopes `public_repo` y `workflow`. GitHub Actions aplica sus propios límites y cuotas.
- El proyecto de Godot debe incluir un preset de exportación Android llamado exactamente `Android`; esta primera versión no firma APKs de publicación.

## Configuración que falta para una versión funcional
1. Crear una GitHub OAuth App desde GitHub Developer Settings, habilitar **Device Flow** y guardar su **Client ID público** en `native/app/src/main/java/com/zapia/godotapk/MainActivity.java`, reemplazando `REPLACE_WITH_GITHUB_OAUTH_CLIENT_ID`. No poner un Client Secret en la app.
2. Probar que esa OAuth App concede `public_repo` y `workflow` mediante Device Flow.
3. Compilar `native/app` con Android SDK/Java 17 (el workflow `android.yml` compila APK debug en GitHub Actions).
4. Hacer una conversión de prueba con un proyecto Godot de ejemplo y comprobar el enlace, borrado del ZIP y limpieza del APK.

## Compilar la app Android

```sh
cd native
gradle assembleDebug
```

El APK de prueba sale en `native/app/build/outputs/apk/debug/app-debug.apk`.

## Estado
Prototipo de código. Falta registrar la OAuth App e integrar su Client ID, compilar y probar el flujo completo en Android. La generación real de proyectos no debe considerarse validada hasta que termine una conversión real en GitHub Actions.
