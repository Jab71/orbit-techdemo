# Orbit 3D Camera Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Добавить в технодемку «Орбиты» псевдо-3D: свободное вращение камеры по XYZ жестами, авто-подгонку масштаба под кадр и размытие в движении.

**Architecture:** Чистая `OrbitSimulation` расширяется камерой (yaw/pitch/roll, инерция) и проекцией 3D→2D; `OrbitView` рисует перспективные орбиты/планету/спутники с motion blur штрихами, масштаб подбирается по ограничивающему прямоугольнику проекции с запасом от краёв.

**Tech Stack:** Kotlin 2.0.20, Android Views/Canvas/Choreographer, JUnit 4.13.2, подписанный release как в v1.0.

**Spec:** `docs/superpowers/specs/2026-12-13-orbit-techdemo-design.md`

## Global Constraints

- Монохром: чёрный фон, всё остальное белое; без текста, свечения, следа-шлейфа, фоновых звёзд.
- Камера: yaw вокруг Y и pitch вокруг X — одним пальцем; roll вокруг Z — twist двумя пальцами; pitch в ±1.45 рад; флинг продолжает вращение с затуханием.
- Сцена при любом повороте не выходит за 84% ширины/высоты кадра (запас от краёв), масштаб сглаживается между кадрами.
- Размытие спутника пропорционально его экранной скорости, в покое равно 0.
- Векторы — в полном разрешении окна; битмапов в рендере нет.
- Версия 1.1 (code 2), тот же пакет и ключ подписи; релизная сборка без ключа падает.

## Review Focus

- Twist двумя пальцами через границу ±π не должен давать скачок угла: дельта нормализуется в (−π, π], проверка Task 2 на уровне нормализации в View и Task 3 сборкой.
- Флинг камеры не должен уводить pitch за ±1.45 и не должен раскручивать yaw до неограниченных скоростей: clamp скоростей ±4 рад/с, тест Task 2.
- Edge-on вид (орбиты линией): fit-масштаб считается по обеим осям отдельно, тест Task 2.
- Спутник за планетой не должен рисоваться поверх неё: дальние — до планеты, ближние — после, проверка Task 2 (знак z) и Task 3.
- dt после паузы не дёргает камеру: clamp dt уже есть, покрыт тестом симуляции.

---

### Task 1: Камера, проекция и размытие в симуляции (TDD)

**Files:**
- Modify: `app/src/main/java/com/example/orbitdemo/OrbitSimulation.kt`
- Modify: `app/src/test/java/com/example/orbitdemo/OrbitSimulationTest.kt`

**Interfaces:**
- Produces (сигнатуры дословно):
  - `class OrbitSimulation()`; `class Orb(val orbitRadius: Float, var angle: Float, val angularSpeed: Float, val size: Float)`; `val orbs` — те же 5 орб, что в v1.0 (0.82×3 speed 0.55, 0.60×2 speed 1.1)
  - `var yaw/pitch/roll: Float` (private set; старт yaw=0, pitch=0.55, roll=0), `var velYaw/velPitch/velRoll: Float` (private set), `var isDraggingCamera: Boolean` (private set)
  - `val ringTilt: Float` (как было: −0.30 + 0.07·sin(elapsed·0.8), elapsed оборачивается по периоду 2π/0.8)
  - `fun update(dtSeconds: Float)`: dt clamp [0, 0.05]; углы орб += speed × boost × dt, boost = 1 + min(1, |vel|₃ × 0.25); углы, yaw, roll нормализуются в [0, 2π); если не drag — yaw/pitch/roll += vel×dt, pitch clamp ±1.45 (при упоре velPitch = 0), velocities ×= exp(−1.6·dt)
  - `fun rotateBy(dYaw: Float, dPitch: Float)`: yaw/pitch +=, pitch clamp ±1.45, velYaw=velPitch=0, `isDraggingCamera = true`
  - `fun rollBy(dRoll: Float)`: roll += (с нормализацией), velRoll = 0
  - `fun endCameraDrag(vYaw: Float, vPitch: Float, vRoll: Float)`: `isDraggingCamera = false`, скорости clamp ±4.0
  - `fun orbScenePoint(orb: Orb): Triple<Float, Float, Float>` = (cos·r, 0f, sin·r)
  - `fun ringPoint(angleRad: Float): Triple<Float, Float, Float>` = (cos·0.47, sin·0.47·sin(ringTilt), sin·0.47·cos(ringTilt))
  - `fun projectPoint(x: Float, y: Float, z: Float): Triple<Float, Float, Float>`: yaw вокруг Y → pitch вокруг X → roll вокруг Z; persp = 3.4 / (3.4 − z2); возвращает (x2·persp, −y2·persp, persp)
  - companion: `fun motionBlurLength(speedPxPerSec: Float, diameterPx: Float): Float` = min(speed × 0.045, diameter × 2.2), не ниже 0
- Consumes: ничего нового.

- [ ] **Step 1: Переписать тесты** под новый API: углы растут и оборачиваются в [0, 2π); `orbScenePoint` на радиусе в плоскости XZ; `projectPoint` при нулевой камере — тождество для (1,0,0) и (0,1,0)→(0,−1,0); yaw=π/2 уводит (1,0,0) в −z (persp < 1); pitch clamp через `rotateBy(0, 10)`; roll оборачивается (`rollBy(7f)` < 2π); флинг: `endCameraDrag(2,0,0)` крутит yaw и скорость затухает к <0.05 за 4 с; clamp скоростей endCameraDrag(99,…) ≤ 4; `motionBlurLength(0, 50)=0`, (100, 50)=4.5, (10000, 50)=110.
- [ ] **Step 2: RED.** Run: `build-apk.cmd testDebugUnitTest`. Expected: compile errors по новому API.
- [ ] **Step 3: Реализовать** расширение симуляции по интерфейсу; старые center/drag/spring API удалить (View ещё на старом API — сборка зелёной будет после Task 2).
- [ ] **Step 4: GREEN.** Run: `build-apk.cmd testDebugUnitTest`. Expected: PASS (Task 3 ещё не сделан — компиляция main упадёт на старом OrbitView; поэтому Step 3 и 4 Task 1 делать одной правкой вместе с временной заглушкой View не нужно: сначала переписать View в Task 2, тесты гонять можно через `testDebugUnitTest` только если main компилируется — порядок: Task 1 и Task 2 выполнять подряд без коммита между ними, тесты подтверждать после Task 2).
- [ ] **Step 5: Коммит** после Task 2.

### Task 2: 3D-рендер и жесты камеры в OrbitView

**Files:**
- Modify: `app/src/main/java/com/example/orbitdemo/OrbitView.kt`

**Interfaces:**
- Consumes: `OrbitSimulation` API из Task 1 (дословно).
- Produces: рендер в полном разрешении: unit = min(w,h)/2 для толщин; центр экрана + проекция; fit-scale: по 72 сэмплам орбит и кольца считаются maxAbsX/maxAbsY проекций (с persp), targetScale = min(0.42·w/maxAbsX, 0.42·h/maxAbsY), сглаживание `scale += (target − scale) × (1−exp(−8·dt))`, первый кадр — снап; орбиты — полилинии белым (alpha 190/150, толщины scale×0.030/0.024); кольцо — сегменты по знаку z (far до планеты, near после), толщина scale×0.025; планета — белый круг радиусом 0.256×scale; спутники — белые круги диаметром orb.size×scale×persp, far до планеты, near после, с motion blur штрихами назад по экранной скорости (4 сегмента alpha 80/55/32/16, длина из `motionBlurLength(speed, diameter)`). Жесты: 1 палец — `rotateBy(dx/w·π·1.2, dy/h·π·1.2)`; 2 пальца — twist угол между пальцами, дельта нормализуется в (−π, π], `rollBy(дельта)`; UP — `endCameraDrag` со скоростями активного указателя в рад/с (roll velocity 0). Multi-touch переякорение и очистка в detach — как в v1.0 фиксе ревью.

- [ ] **Step 1: Переписать `OrbitView`** по интерфейсу выше.
- [ ] **Step 2: Собрать и прогнать тесты.** Run: `build-apk.cmd testDebugUnitTest assembleRelease`. Expected: `BUILD SUCCESSFUL`, тесты Task 1 зелёные; grep `Bitmap` пуст.
- [ ] **Step 3: Коммит** симуляции и рендера.

### Task 3: Версия 1.1, README, публикация

**Files:**
- Modify: `app/build.gradle.kts` (versionCode 2, versionName "1.1")
- Modify: `README.md` (жесты камеры XYZ, размытие, авто-подгонка)

**Interfaces:**
- Consumes: подписанный `app-release.apk`.
- Produces: релиз `v1.1` в `Jab71/orbit-techdemo` с новым ассетом.

- [ ] **Step 1: Бамп версии и README.**
- [ ] **Step 2: Финальная проверка.** Run: `build-apk.cmd clean testDebugUnitTest assembleRelease`; `apksigner verify` (exit 0, тот же CN=Jab71); badging: versionCode 2, versionName 1.1.
- [ ] **Step 3: Коммит, пуш, релиз.** `gh release create v1.1 app-release.apk`. Ссылку — пользователю.

---

## Self-Review

- Spec coverage: XYZ-камера и флинг → Task 1+2; авто-fit с запасом → Task 2 (fit-scale) + тест проекции Task 1; motion blur → Task 1 (формула) + Task 2 (штрихи); монохром/без текста/без следа → Task 2; подпись и версия 1.1 → Task 3. Пробелов нет.
- Step scan: шаги проверяемы; нюанс порядка Task 1/2 (компиляция main) явно оговорён в Task 1 Step 4.
- Type consistency: API симуляции Task 1 дословно потребляется Task 2.
- Review Focus: twist-нормализация, clamp pitch/скоростей, edge-on fit и порядок far/near — пункты тестов Task 1; detach — Task 2.
- Proportion: соразмерно спеке; код — только контракты.
