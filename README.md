# Орбиты — Android-технодемка

Маленькая демка: белый силуэт планеты с кольцом и спутники
на двух орбитах плавно летают на чёрном фоне. Текста и меню нет —
только движение.

## Управление

- Тяни пальцем по экрану — система едет за пальцем с инерцией.
- Отпусти с движением (флинг) — спутники и система летят дальше
  и мягко возвращаются к центру пружиной.
- Вращение стихийное: внутренняя орбита крутится быстрее внешней.

## Сборка

Первый раз поставь портативный toolchain (JDK 17 + Android SDK 35 + Gradle,
~1–2 ГБ, интернет нужен; Android Studio не требуется):

```bat
powershell -ExecutionPolicy Bypass -File setup-toolchain.ps1
powershell -ExecutionPolicy Bypass -File setup-signing.ps1
```

Дальше, из папки проекта, собирается только подписанный релиз:

```bat
build-apk.cmd clean testDebugUnitTest assembleRelease
```

Готовый APK: `app\build\outputs\apk\release\app-release.apk`.
Он подписан стабильным релизным ключом из `%USERPROFILE%\tools\signing`
(пароли — в локальном `keystore.properties`, в git он не попадает).
Ключ не теряй и сделай его бэкап: потеряешь — не сможешь обновлять
приложение у установивших его пользователей.

Установка на телефон: скачай APK, разреши установку из этого источника
и открой файл. Подпись та же у всех версий, обновления ставятся поверх.

## Структура

- `OrbitSimulation.kt` — чистая логика без Android (углы, инерция, пружина), unit-тесты в `OrbitSimulationTest.kt`.
- `OrbitView.kt` — отрисовка векторов в полном разрешении экрана, цикл Choreographer, жест пальца.
- `MainActivity.kt` — полноэкранный хост (immersive, портрет).
- Дизайн и план: `docs/superpowers/specs/`, `docs/superpowers/plans/`.

Пакет `com.example.orbitdemo`, minSdk 24.
