# Orbit Interactions (zoom, спутники, инверсия) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Добавить в технодемку pinch-зум фокуса, захват и раскрутку отдельных спутников пальцем и инверсию картинки тапом по планете.

**Architecture:** `OrbitSimulation` расширяется зумом (цель+плавный подход), инверсией (цель+плавный переход) и индивидуальной скоростью каждой орбы; `OrbitView` добавляет pinch/twist одновременно, hit-тест спутников и планеты по последним экранным позициям, цвета едут от `invertT`.

**Tech Stack:** Kotlin 2.0.20, Android Views/Canvas/Choreographer/VelocityTracker, JUnit 4, подписанный release как в v1.1.

**Spec:** `docs/superpowers/specs/2026-12-13-orbit-techdemo-design.md`

## Global Constraints

- Монохром инвертируется целиком (фон ↔ элементы), переход плавный ~0.25 с, в покое ровно 0 или 1.
- Pinch-зум clamp 0.55–2.4, фокус — центр сцены/планета; авто-fit без зума не выходит за 84% кадра.
- Захват спутника имеет приоритет над камерой; второй палец во время захвата завершает его с флингом этой орбы и включает pinch/twist.
- Версия 1.2 (code 3), тот же пакет и ключ; релиз без ключа запрещён (fail-fast из v1.0).

## Review Focus

- Захват спутника у края экрана при pinch-зуме: hit-тест по экранным позициям последнего кадра, проверка Task 2.
- Тап по планете во время флинга камеры не должен срабатывать: инверсия только при коротком касании без сдвига (<250 мс и <16 px), проверка Task 2.
- Twist и pinch одновременно: span-отношение и угол считаются независимо, при переходе 2→1 переякорение как в фиксе 3D-инкремента.
- Инверсия посреди флинга камеры не должна ломать инерцию: invertT идёт своим сглаживанием независимо, тест Task 1.
- Захваченный спутник не должен «прилипать» к пальцу рывком: угол — из обратной проекции, дельта нормализуется в (−π, π], тест Task 1 (roundtrip проекции).

---

### Task 1: Сим: зум, инверсия, своя скорость орб (TDD)

**Files:**
- Modify: `app/src/main/java/com/example/orbitdemo/OrbitSimulation.kt`
- Modify: `app/src/test/java/com/example/orbitdemo/OrbitSimulationTest.kt`

**Interfaces:**
- Produces (дополнения к существующему API из 3D-инкремента):
  - `Orb` получает `var extraAngleVel: Float = 0f`
  - `var zoom: Float` (private set, старт 1f), `var zoomTarget: Float` (private set, старт 1f); `fun pinchZoom(factor: Float)` — `zoomTarget = (zoomTarget*factor).coerceIn(0.55f, 2.4f)`
  - `var invertT: Float` (private set, 0..1), `var invertTarget: Float` (private set); `fun toggleInversion()` — цель 1↔0
  - `fun spinOrb(orb: Orb, dAngle: Float)` — угол += dAngle (wrap), extraAngleVel = 0
  - `fun flingOrb(orb: Orb, extraVel: Float)` — extraAngleVel clamp ±6
  - `fun orbitalAngleFromScreen(sx: Float, sy: Float): Float` — обратные повороты (roll⁻¹ → pitch⁻¹ → yaw⁻¹) вектора (sx, −sy, 0), результат atan2(z, x) в [0, 2π)
  - `update`: zoom и invertT плавно идут к целям с `1−exp(−10dt)`; угол орбы += (speed×boost + extraAngleVel)×dt; extraAngleVel ×= exp(−1.4dt), при |v| < 0.001 → 0
- Consumes: существующий API камеры/проекции без изменений.

- [ ] **Step 1: Дописать тесты**: zoom clamp сверху/снизу через pinchZoom(100)/pinchZoom(0.001); zoom сглаживание (после pinchZoom(2) один update(1/60) zoom между 1 и 2, через 2 с ≈2); инверсия: toggle → через 2 с invertT≈1, второй toggle → ≈0; spinOrb двигает угол и обнуляет extraVel; flingOrb: после fling(3) угол за 0.5 с уходит больше чем base speed×0.5 + 0.8, extraVel затухает; roundtrip: при камере (yaw 0.6, pitch доведённый rotateBy до 0.8, roll 0.4) orbitalAngleFromScreen(projectPoint(orbScenePoint)) ≈ исходный угол орбы (с точностью 1e-3 по окружности).
- [ ] **Step 2: RED.** Run: `build-apk.cmd testDebugUnitTest`. Expected: unresolved references на новый API.
- [ ] **Step 3: Реализовать** дополнения в симуляции.
- [ ] **Step 4: GREEN.** Run: `build-apk.cmd testDebugUnitTest`. Expected: PASS (main пока не компилируется из-за старого View — поэтому Task 1+2 без коммита между ними, подтверждение после Task 2).
- [ ] **Step 5: Коммит** после Task 2.

### Task 2: Жесты и рендер: pinch, захват орбиты, тап-планеты, инверсия

**Files:**
- Modify: `app/src/main/java/com/example/orbitdemo/OrbitView.kt`

**Interfaces:**
- Consumes: API Task 1 + существующий API камеры (дословно).
- Produces:
  - Цвета кадра из `sim.invertT` (t): фон gray = lerp(4, 255, t); элементы gray = lerp(255, 4, t); орбиты lerp(190→65, 150→105); blur-сегменты lerp(215−i·38 → 40+i·38). Paint-цвета выставляются каждый кадр.
  - Эффективный масштаб = fitScaleCurrent × sim.zoom.
  - Hit-тест: `lastSatXY` (px, по 2 на орбу) и `lastPlanetRadiusPx` обновляются в onDraw; DOWN: ближайший спутник в радиусе max(диаметр×0.9, 36px) → grabbedOrb; иначе если внутри планеты — кандидат тапа (tapPlanet=true, время/точка); иначе камера.
  - Захват: MOVE 1 пальцем — `orbitalAngleFromScreen` текущего пальца (нормализованные (x−cx)/scale, (y−cy)/scale), дельта к prevAngle нормализуется в (−π, π], `spinOrb(orb, delta)`; скорость для флинга — сглаженная по последним MOVE (`vel = lerp(vel, delta/dt, 0.5)`); UP — `flingOrb(orb, vel)`. Захваченный спутник рисуется ×1.25.
  - Pinch/twist: при 2 пальцах span-отношение → `pinchZoom(ratio)`, угол twist → `rollBy(−delta)`; prevSpan/prevTwist сбрасываются при смене числа пальцев; переход 2→1 переякоряет last и чистит tracker (как в 3D-фиксах).
  - Тап планеты: UP при tapPlanet, <250 мс и сдвиг <16 px → `toggleInversion()`, камера при этом не флингится.

- [ ] **Step 1: Переписать жесты и цвета в `OrbitView`** по интерфейсу выше.
- [ ] **Step 2: Собрать и прогнать тесты.** Run: `build-apk.cmd testDebugUnitTest assembleRelease`. Expected: `BUILD SUCCESSFUL`, тесты Task 1 зелёные.
- [ ] **Step 3: Коммит** симуляции и рендера.

### Task 3: Версия 1.2, README, публикация

**Files:**
- Modify: `app/build.gradle.kts` (versionCode 3, versionName "1.2")
- Modify: `README.md` (жесты: pinch, захват спутника, тап-планеты)

**Interfaces:**
- Consumes: подписанный `app-release.apk`.
- Produces: релиз `v1.2` в `Jab71/orbit-techdemo`.

- [ ] **Step 1: Бамп версии и README.**
- [ ] **Step 2: Проверка.** Run: `build-apk.cmd clean testDebugUnitTest assembleRelease`; apksigner exit 0; badging versionCode 3 / 1.2.
- [ ] **Step 3: Коммит, пуш, релиз** `v1.2` с ассетом, ссылку пользователю.

---

## Self-Review

- Spec coverage: pinch-зум → Task 1 (zoom) + Task 2 (span); захват/флинг орбы → Task 1 (extraVel, обратная проекция) + Task 2 (hit-тест); инверсия тапом → Task 1 (invertT) + Task 2 (тап-детект, цвета); версия/подпись → Task 3. Пробелов нет.
- Step scan: шаги проверяемы; RED на уровне компиляции тестов — как в прошлых инкрементах.
- Type consistency: API Task 1 дословно потребляется Task 2.
- Review Focus: pinch при захвате, тап во время флинга, twist+pinch, инверсия во флинге, рывок захвата — отражены в Task 1/2.
- Proportion: соразмерно спеке.
