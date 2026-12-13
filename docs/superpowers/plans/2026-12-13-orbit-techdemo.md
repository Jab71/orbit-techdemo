# Orbit Techdemo Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Android-технодемка «Орбиты»: монохромный силуэт на чёрном, спутники вращаются по двум орбитам, систему можно плавно тянуть пальцем с инерцией и флингом.

**Architecture:** Тот же принцип, что в прошлых проектах: чистая Kotlin-симуляция (`OrbitSimulation`, unit-тесты) отдельно, рисует её `OrbitView` (Custom View + Choreographer, векторы в полном разрешении экрана), `MainActivity` — полноэкранный хост без текста.

**Tech Stack:** Kotlin 2.0.20, AGP 8.7.3, Gradle 8.9 (wrapper), JDK 17 + Android SDK 35 (портативно в `.toolchain/`), JUnit 4.13.2. Подпись — стабильный релизный ключ в `%USERPROFILE%\tools\signing`.

**Spec:** `docs/superpowers/specs/2026-12-13-orbit-techdemo-design.md`

## Global Constraints

- Монохром: чёрный фон `#040408`, всё остальное — белое; других цветов нет.
- Вид сверху: две круговые орбиты (толстые линии), планета в центре.
- Без текста, свечения, следа за спутниками, звёздного фона, внутренней полосы и тени на планете; задняя дуга кольца не видна (планета сплошным силуэтом).
- Векторы рисуются в полном разрешении экрана; никаких низкорезных битмапов.
- Только портрет, minSdk 24, compileSdk/targetSdk 35.
- Раздаваемый APK — только подписанный релизным ключом; ключ и `keystore.properties` в git не попадают.
- Пакет `com.example.orbitdemo`, имя приложения «Орбиты», versionCode 1, versionName «1.0».

## Review Focus

- Сильный флинг не должен уносить систему за экран: центр жёстко ограничен ±0.45 (в единицах половины меньшей стороны), тест Task 2.
- Скачок dt после паузы/фона не должен дёргать анимацию: dt зажимается в [0, 0.05], тест Task 2.
- Цикл Choreographer не должен дублироваться при detach/attach: callbacks снимаются в `onDetachedFromWindow`, проверка Task 3.
- Пересоздание окна с другим размером: орбиты считаются от меньшего размера экрана каждый кадр, проверка Task 3.
- В `OrbitView` не должно быть низкорезных битмапов (весь смысл — высокое разрешение): grep-проверка Task 3/4.

---

### Task 1: Toolchain, каркас проекта и подпись

**Files:**
- Create: `setup-toolchain.ps1` (адаптация прежнего: JDK 17 с Adoptium, cmdline-tools `commandlinetools-win-11076708_latest.zip`, Gradle 8.9, пакеты `platforms;android-35`, `build-tools;35.0.0`, `platform-tools` — всё в `.toolchain/`)
- Create: `setup-signing.ps1` (новый ключ `tools\signing\orbit-release.jks`, alias `orbit`, RSA 3072, 10000 дней; пароль — в локальный `keystore.properties`; если ключ/файл уже есть — no-op)
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `app/build.gradle.kts` (AGP 8.7.3, Kotlin 2.0.20, signingConfigs.release из `keystore.properties`), `app/src/main/AndroidManifest.xml` (портрет, без текста в UI), `app/src/main/java/com/example/orbitdemo/MainActivity.kt` (пустой), `app/src/main/res/values/{strings,themes,colors}.xml`, `build-apk.cmd` (локальный `.toolchain`), `.gitignore` (`.toolchain/`, `keystore.properties`, `*.jks`, `build/`, `*/build/`, `*.log`, `.superpowers/`, `local.properties`)

**Interfaces:**
- Produces: собираемый пустой APK; `build-apk.cmd testDebugUnitTest assembleRelease`; `keystore.properties` (локально).
- Consumes: ничего.

- [ ] **Step 1: Установить toolchain** скриптом из Task 1. Run: `powershell -ExecutionPolicy Bypass -File setup-toolchain.ps1`. Expected: `TOOLCHAIN OK`, JDK/Android SDK/Gradle в `.toolchain/`.
- [ ] **Step 2: Создать ключ и каркас**, сгенерировать wrapper портативным Gradle, `git init -b main`, конфиг user `Jab71 <368483344+Jab71@users.noreply.github.com>`.
- [ ] **Step 3: Собрать пустой подписанный release.** Run: `build-apk.cmd testDebugUnitTest assembleRelease`. Expected: `BUILD SUCCESSFUL`, `app-release.apk` подписан (не `-unsigned`).
- [ ] **Step 4: Коммит** каркаса (без `keystore.properties` и `.toolchain`).

### Task 2: Симуляция орбит (чистый Kotlin, TDD)

**Files:**
- Create: `app/src/main/java/com/example/orbitdemo/OrbitSimulation.kt`
- Test: `app/src/test/java/com/example/orbitdemo/OrbitSimulationTest.kt`

**Interfaces:**
- Produces:
  - `class OrbitSimulation()`; `class Orb(val orbitRadius: Float, var angle: Float, val angularSpeed: Float, val size: Float)` (единицы — доли половины меньшей стороны экрана)
  - `val orbs: List<Orb>` = 5 орб: внешняя орбита (radius 0.82, speed 0.55): 3 шт, sizes 0.115/0.095/0.080; внутренняя (radius 0.60, speed 1.1): 2 шт, sizes 0.105/0.085; начальные углы любые фиксированные
  - `var centerX/centerY: Float` (private set), `var velocityX/velocityY: Float` (private set), `var isDragging: Boolean` (private set), `val ringTilt: Float` = `-0.30f + 0.07f * sin(elapsed * 0.8f)`
  - `fun update(dtSeconds: Float)`: dt зажимается в [0, 0.05]; углы += speed × boost × dt, boost = `1 + min(1, |velocity| * 0.8)`; если drag — центр экспоненциально тянется к цели (коэф. 14/с); если нет — пружина `accel = -7*center - 3.4*velocity`, полуявный Эйлер; центр всегда в ±0.45
  - `fun dragTo(x: Float, y: Float)`: цель с clamp ±0.35, `isDragging = true`
  - `fun endDrag(velocityX: Float, velocityY: Float)`: `isDragging = false`, скорость с clamp ±3.0
  - `fun orbPosition(orb: Orb): Pair<Float, Float>` = центр + (cos·radius, sin·radius)
- Consumes: JUnit4 (Task 1).

- [ ] **Step 1: Написать падающие тесты**: углы растут на speed×dt; позиция орбы на расстоянии radius от центра; drag не телепортирует центр (за 1/60 с — менее 0.1 из 0.3) и доходит до цели за секунды; `dragTo(10, -10)` целится не дальше ±0.35; после флинга центр уходит по скорости и пружиной возвращается к <0.05 за 4 с; сильный флинг (3,3) не уводит центр дальше 0.45 ни в один момент за 4 с; `update(10f)` двигает угол не больше чем на speed×0.05; `ringTilt` за 10 с остаётся в [-0.37, -0.23] и реально меняется.
- [ ] **Step 2: Убедиться, что тесты падают.** Run: `build-apk.cmd testDebugUnitTest`. Expected: unresolved reference `OrbitSimulation`.
- [ ] **Step 3: Реализовать `OrbitSimulation`** по интерфейсу выше.
- [ ] **Step 4: Прогнать тесты.** Run: `build-apk.cmd testDebugUnitTest`. Expected: PASS всех тестов.
- [ ] **Step 5: Коммит** логики и тестов.

### Task 3: Экран — OrbitView и MainActivity

**Files:**
- Create: `app/src/main/java/com/example/orbitdemo/OrbitView.kt`
- Modify: `app/src/main/java/com/example/orbitdemo/MainActivity.kt`, `AndroidManifest.xml` (portrait, `windowSoftInputMode` не нужен, тема без ActionBar)

**Interfaces:**
- Consumes: `OrbitSimulation`, `Orb`, `orbPosition`, `ringTilt` (Task 2) — сигнатуры дословно.
- Produces: полноэкранное приложение без текста: `OrbitView` в `onDraw` рисует на канвасе в пикселях окна (unit = min(w,h)/2): чёрный фон; орбиты кругами радиусами 0.82/0.60 × unit белым (alpha 190, толщина unit×0.030; alpha 150, толщина unit×0.024); кольцо планеты эллипсом (a=0.47×unit, b=0.14×unit, tilt=`ringTilt`, толщина unit×0.025, белый) до планеты; планета белым кругом радиусом 0.256×unit; спутники белыми кругами диаметром `orb.size × unit` по `orbPosition`. Цикл — Choreographer (старт в `onAttachedToWindow`, стоп в `onDetachedFromWindow`), dt из frameTime. Жест: DOWN запоминает точку и центр, MOVE → `dragTo(startCenter + delta/unit)`, UP/CANCEL → `VelocityTracker` → `endDrag(vx/unit, vy/unit)`. `MainActivity`: `setContentView(OrbitView(this))`, immersive скрытие системных баров (`WindowInsetsControllerCompat`, `BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`), портрет.

- [ ] **Step 1: Реализовать `OrbitView`** по интерфейсу выше (Paint с AA, без битмапов и аллокаций в кадре, кроме неизбежных).
- [ ] **Step 2: Реализовать `MainActivity`** (immersive, без layout-файла).
- [ ] **Step 3: Собрать и проверить.** Run: `build-apk.cmd testDebugUnitTest assembleRelease`. Expected: `BUILD SUCCESSFUL`; grep по `OrbitView.kt`: нет `Bitmap`/`createBitmap`; callbacks снимаются в detach.
- [ ] **Step 4: Коммит** экрана.

### Task 4: Иконка, README, публикация на GitHub

**Files:**
- Create: `app/src/main/res/drawable/ic_launcher_foreground.xml` (вектор: белый круг + кольцо-эллипс), `drawable/ic_launcher_background.xml` (чёрный), `mipmap-anydpi-v26/ic_launcher{,_round}.xml`, PNG-иконки mdpi..xxxhdpi (генератор — временный PowerShell-скрипт, файлы коммитятся, скрипт нет)
- Create: `README.md` (что это, жест, сборка `assembleRelease`, подпись, где ключ)
- Modify: `AndroidManifest.xml` (`android:icon="@mipmap/ic_launcher"`, `roundIcon`)

**Interfaces:**
- Consumes: подписанный `app-release.apk` (Task 3).
- Produces: публичный репозиторий `Jab71/orbit-techdemo` (ветка main) и релиз `v1.0` с ассетом `app-release.apk`.

- [ ] **Step 1: Иконка** по интерфейсу выше.
- [ ] **Step 2: README.**
- [ ] **Step 3: Финальная проверка.** Run: `build-apk.cmd clean testDebugUnitTest assembleRelease`, `apksigner verify --print-certs` (сертификат Jab71, exit 0), `aapt2 dump badging` (package `com.example.orbitdemo`, versionCode 1, versionName 1.0, label «Орбиты»).
- [ ] **Step 4: Опубликовать.** `git add/commit/push`, `gh repo create orbit-techdemo --public --source=. --remote=origin --push`, `gh release create v1.0 app-release.apk`. Ссылку на прямой APK — пользователю.

---

## Self-Review

- Spec coverage: монохром/силуэт/без текста → Task 3; орбиты и вращение → Task 2+3; drag/инерция/пружина → Task 2+3; высокое разрешение без битмапов → Task 3 + grep; подпись → Task 1+4; публикация → Task 4. Пробелов нет.
- Step scan: каждый шаг — одно действие с проверяемым результатом; тела алгоритмов не расписаны, контракты и значения из спеки зафиксированы.
- Type consistency: сигнатуры `OrbitSimulation`/`Orb` Task 2 = потребление в Task 3 дословно.
- Review Focus: флинг за экран и dt-пик — тесты Task 2; detach/attach и ресайз — проверка Task 3; отсутствие битмапов — grep Task 3/4.
- Proportion: план соразмерен спеке; код в плане — только контракты и ключевые ассерты.
