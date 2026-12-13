# Orbit Planes + Intro Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Дефолт в инверсии как на референсе, быстрое интро-вылет со вспышкой, автоповорот плоскостей орбит в разные стороны и захват отдельной орбиты пальцем.

**Architecture:** `OrbitSimulation` получает по плоскости на орбиту (yaw/pitch, автоповорот ±, инерция, held), интро-зум в `update`, дефолтную инверсию; `orbScenePoint`/`orbitalAngleFromScreen` учитывают плоскость своей орбы. `OrbitView` добавляет hit-test линии орбиты, вспышку интро и инвертированные по умолчанию краски через invertT.

**Tech Stack:** Kotlin 2.0.20, Android Views/Canvas/Choreographer, JUnit 4, подписанный release.

**Spec:** `docs/superpowers/specs/2026-12-13-orbit-techdemo-design.md`

## Global Constraints

- Дефолт: invertT=invertTarget=1 (белый фон, чёрные элементы), zoomTarget=0.55 (система далеко), pitch камеры 0.55.
- Интро: старт zoom=2.3 → 0.55 ease-out за 0.95 с; pinch отменяет интро; вспышка в View ~0.35 с.
- Плоскости орбит: внешняя автоповорот −0.31 рад/с, внутренняя +0.42 рад/с; pitch плоскости clamp ±1.2.
- Pinch clamp расширяется вниз до 0.35 (дефолт 0.55 внутри диапазона).
- Версия 1.3 (code 4), та же подпись; релиз без ключа запрещён.

## Review Focus

- Захват орбиты не должен срабатывать вместо спутника/планеты: приоритет спутник > планета > линия орбиты > камера (Task 2).
- Удерживаемая плоскость не должна получать автоповорот, остальные крутятся (Task 1 тест).
- Roundtrip `orbitalAngleFromScreen` при повёрнутой плоскости орбы (Task 1 тест).
- Интро при пересоздании View не должно залипать в zoom=2.3, если пользователь уже зумил (pinch отменяет интро; Task 1 тест отмены).
- Вспышка не должна оставаться на экране при detach/attach: таймер вспышки в View от attach, проверка Task 2.

---

### Task 1: Симуляция: плоскости орбит, интро, дефолт-инверсия (TDD)

**Files:**
- Modify: `app/src/main/java/com/example/orbitdemo/OrbitSimulation.kt`
- Modify: `app/src/test/java/com/example/orbitdemo/OrbitSimulationTest.kt`

**Interfaces:**
- Produces (дополнения/изменения к API v1.2):
  - `class OrbitPlane(var yaw: Float, var pitch: Float, val autoSpeed: Float)` внутри симуляции; доп. поля `var velYaw/velPitch: Float = 0f`, `var held: Boolean = false`
  - `val orbitPlanes: List<OrbitPlane>` = [внешняя (pitch 0.30, autoSpeed −0.31), внутренняя (pitch −0.22, autoSpeed +0.42)]; `Orb` получает `val planeIndex: Int` (0 — внешняя для orbs[0..2], 1 — внутренняя для orbs[3..4])
  - `fun orbitScenePoint(planeIndex: Int, angleRad: Float): Triple<Float,Float,Float>` — локальная точка орбиты, повёрнутая yaw→pitch своей плоскости; `orbScenePoint(orb)` делегирует в неё
  - `fun rotatePlane(index: Int, dYaw: Float, dPitch: Float)` — yaw wrap, pitch clamp ±1.2, velocities = 0, `held = true`
  - `fun endPlaneDrag(index: Int, vYaw: Float, vPitch: Float)` — held=false, скорости clamp ±4
  - `fun releaseAllPlanes()` — held=false, velocities=0 у всех
  - `orbitalAngleFromScreen(sx, sy, planeIndex: Int = 0)` — после обратных поворотов камеры обратные повороты плоскости (pitch⁻¹, yaw⁻¹) для луча и центра камеры, затем пересечение с y=0
  - Дефолты: `invertT=invertTarget=1f`, `zoom=2.3f`, `zoomTarget=0.55f`, `introActive=true`, `introElapsed` private set
  - `fun restartIntro()` — introElapsed=0, introActive=true, zoom=2.3 (zoomTarget не трогает до конца интро)
  - `update`: если introActive — zoom по easeOutCubic(introElapsed/0.95) от 2.3 к 0.55, в конце introActive=false и zoomTarget=0.55; иначе обычное сглаживание к zoomTarget; pinchZoom при introActive сначала отменяет интро (`introActive=false; zoomTarget=zoom`), clamp цели [0.35, 2.4]; плоскости: если !held — yaw += (autoSpeed+velYaw)·dt (wrap), pitch += velPitch·dt clamp ±1.2 (при упоре velPitch=0), vel×=exp(−1.4dt)
- Consumes: существующий API камеры/проекции без изменений сигнатур, кроме новых полей.

- [ ] **Step 1: Обновить/дописать тесты**: дефолт инверсии (invertT=1 на старте); интро: после update(1/60) zoom между 0.55 и 2.3 и < 2.3, через ~1 с zoom≈0.55 и introActive=false; pinch отменяет интро (introActive=false после pinchZoom); held-плоскость не крутится автоповоротом, а другая крутится в свою сторону (знаки yaw за 1 с: внешняя <0, внутренняя >0); rotatePlane clamp pitch ±1.2; endPlaneDrag скорости clamp ±4 и held снят; roundtrip orbitalAngleFromScreen с повёрнутой плоскостью (plane yaw 0.7/pitch 0.4 через rotatePlane, орба своей плоскости).
- [ ] **Step 2: RED.** Run: `build-apk.cmd testDebugUnitTest`. Expected: unresolved references нового API.
- [ ] **Step 3: Реализовать** дополнения симуляции; старые тесты на zoom clamp снизу обновить под min 0.35 и дефолт 0.55.
- [ ] **Step 4: GREEN** после Task 2 (main не компилируется со старым View). Run: `build-apk.cmd testDebugUnitTest assembleRelease`. Expected: PASS + сборка.
- [ ] **Step 5: Коммит** после Task 2.

### Task 2: OrbitView: плоскости, захват орбиты, интро-вспышка

**Files:**
- Modify: `app/src/main/java/com/example/orbitdemo/OrbitView.kt`

**Interfaces:**
- Consumes: API Task 1 (дословно).
- Produces:
  - Сэмплы орбит считаются через `sim.orbitScenePoint(planeIndex, angle)`; экранные позиции сэмплов сохраняются в `lastOrbitXY` (2 плоскости × 72 × 2) для hit-теста.
  - Hit-тест DOWN: спутник (как раньше) > планета (тап-кандидат) > ближайший сэмпл орбиты в радиусе max(48px, scale×0.05) → grabbedPlane (сразу `rotatePlane(idx, 0, 0)`) > камера.
  - MOVE плоскости: `rotatePlane(idx, dx/width·π·1.2, dy/height·π·1.2)` инкрементально; UP: `endPlaneDrag` со скоростями трекера в тех же единицах; POINTER_DOWN при захваченной плоскости завершает её флингом и включает pinch/twist.
  - Вспышка: `introStartNanos` в onAttachedToWindow (+ `sim.restartIntro()`), в конце onDraw белый прямоугольник с alpha = clamp(1 − elapsed/0.35)·255, если elapsed < 0.35 с.
  - Цвета уже едут от invertT (дефолт 1 = белый фон/чёрные элементы — без изменений в коде цветов).

- [ ] **Step 1: Переписать части OrbitView** по интерфейсу (сэмплы через плоскости, хранение экранных сэмплов, захват орбиты, вспышка, restartIntro в attach).
- [ ] **Step 2: Собрать и прогнать тесты.** Run: `build-apk.cmd testDebugUnitTest assembleRelease`. Expected: `BUILD SUCCESSFUL`, тесты Task 1 зелёные.
- [ ] **Step 3: Коммит** симуляции и рендера.

### Task 3: Версия 1.3, README, публикация

**Files:**
- Modify: `app/build.gradle.kts` (versionCode 4, versionName "1.3")
- Modify: `README.md` (интро, автоповорот плоскостей, захват орбиты)

**Interfaces:**
- Consumes: подписанный `app-release.apk`.
- Produces: релиз `v1.3` в `Jab71/orbit-techdemo`.

- [ ] **Step 1: Бамп версии и README.**
- [ ] **Step 2: Проверка.** Run: `build-apk.cmd clean testDebugUnitTest assembleRelease`; apksigner exit 0; badging 4/1.3.
- [ ] **Step 3: Коммит, пуш, релиз** `v1.3`, ссылку пользователю.

---

## Self-Review

- Spec coverage: дефолт-инверсия и далёкий ракурс → Task 1 (дефолты) + Task 3 (версия); интро+вспышка → Task 1 (zoom) + Task 2 (вспышка/restart); автоповорот плоскостей в разные стороны → Task 1; захват орбиты → Task 2; roundtrip с плоскостью → Task 1 тест. Пробелов нет.
- Step scan: Task 1/2 без коммита между ними оговорён; шаги проверяемы.
- Type consistency: API Task 1 дословно в Task 2.
- Review Focus: приоритет жестов — Task 2; held-плоскость — тест Task 1; pinch-отмена интро — тест Task 1; вспышка при detach — Task 2 (таймер от attach).
- Proportion: соразмерно спеке.
