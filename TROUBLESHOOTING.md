# Troubleshooting Guide — Pocket Mischief

실제 Android 기기(특히 Android 14·15+, Samsung One UI, Galaxy Z Fold)에서 개발·테스트·배포 시 발생할 수 있는 문제들을 **증상 → 근본 원인 → 진단 방법 → 해결 방법** 순서로 정리한 트러블슈팅 노트입니다.

---

## 1. Android 14·15+ Foreground Service 즉시 크래시
- **증상**: 서비스 스위치를 켜자마자 앱이 강제 종료되며 Logcat에 `MissingForegroundServiceTypeException` 또는 `SecurityException: Starting FGS with type specialUse` 발생.
- **근본 원인**:
  1. `AndroidManifest.xml`에 `FOREGROUND_SERVICE_SPECIAL_USE` 권한 또는 `android:foregroundServiceType="specialUse"`가 누락됨.
  2. `<service>` 내부에 `<property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" ... />`가 누락됨.
  3. `onCreate()`에서 `startForeground(id, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)`를 5초 이내에 호출하지 않음.
- **진단 방법**:
  ```bash
  adb logcat -s AndroidRuntime:E ActivityManager:W
  ```
- **해결 방법**:
  - `AndroidManifest.xml`의 `<uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />`, `foregroundServiceType="specialUse"`, `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` 3가지가 모두 선언되어 있는지 확인.
  - API 34+ 분기(`Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE`)로 3-인자 `startForeground()` 호출.

---

## 2. 상단 알림(일시정지 / 종료 버튼)이 보이지 않음
- **증상**: 고양이는 화면에 뜨는데 상단 알림창에 일시정지/종료 컨트롤이 안 보임.
- **근본 원인**: Android 13(API 33)+에서는 `POST_NOTIFICATIONS` 런타임 권한이 거부되어 있으면 Foreground Service 알림이 사용자에게 숨겨집니다.
- **진단 방법**:
  ```bash
  adb shell dumpsys notification --noredact | grep -A 5 com.pocketmischief.app
  ```
- **해결 방법**:
  - `MainActivity`의 **알림 권한 [선택]** 카드에서 `허용`을 눌러 권한 부여.
  - 이미 두 번 거절했다면 Android 설정 > 앱 > Pocket Mischief > 알림에서 수동 활성화.

---

## 3. 고양이를 드래그할 때 화면이 심하게 떨리거나(지터링) 탭과 구분이 안 됨
- **증상**: 손가락으로 고양이를 끌면 좌우로 덜덜 떨리거나, 살짝 눌렀는데 드래그로 오인됨.
- **근본 원인**:
  - `WindowManager` 오버레이 창의 위치(`params.x/y`)를 바꾸면서 동시에 뷰 기준 상대 좌표(`event.x / event.y`)를 쓰면 좌표계가 매 프레임 이동해 피드백 루프(떨림)가 생깁니다.
  - `touchSlop` 임계값 없이 `ACTION_MOVE` 첫 이벤트부터 드래그로 처리하면 손가락 미세 흔들림도 드래그가 됩니다.
- **진단 방법**: `PetOverlayView.onTouchEvent()`에서 `event.x` 대신 `event.rawX`를 쓰는지, `ViewConfiguration.get(context).scaledTouchSlop`과 비교하는지 확인.
- **해결 방법**: `downRawX/downRawY` 기준 이동 거리가 `scaledTouchSlop`을 넘을 때만 `isDragging = true`로 전환하고, 이동량은 `event.rawX - lastRawX`로 계산.

---

## 4. "나올 앱"을 선택했는데도 고양이가 안 나타나거나 5초마다 사라짐
- **증상**:
  - Case A: 서비스를 켰는데 고양이가 아예 안 보임.
  - Case B: 선택한 앱을 쓰고 있는데 몇 초 뒤에 고양이가 갑자기 사라짐.
- **근본 원인**:
  - Case A: `PACKAGE_USAGE_STATS` 권한이 허용된 상태에서 **선택된 앱이 0개**이면 의도대로 고양이가 숨겨집니다. (또는 권한이 없고 "앱 감지 없이 항상 표시" 토글이 OFF인 경우)
  - Case B: `UsageStatsManager.queryEvents(now - 5000, now)`만 조회하고 캐싱하지 않으면, 사용자가 5초 이상 같은 앱에 머무를 때 새 `ACTIVITY_RESUMED` 이벤트가 없어 `null`이 반환됩니다.
- **진단 방법**:
  ```bash
  adb shell appops get com.pocketmischief.app GET_USAGE_STATS
  ```
- **해결 방법**:
  - `AppUsageDetector`처럼 `cachedForegroundPackage`에 마지막 `ACTIVITY_RESUMED` 패키지를 유지하고, 새 이벤트가 들어올 때만 갱신합니다.
  - 설정 화면에서 최소 1개 이상의 대상 앱을 선택하거나, 앱 사용 기록 권한 없이 테스트할 때는 **앱 감지 없이 항상 표시 (기본 모드)**를 ON으로 켭니다.

---

## 5. 앱 선택 다이얼로그에 설치된 앱 목록이 비어 있거나 일부만 나옴
- **증상**: "앱 선택" 버튼을 눌렀는데 리스트가 비어 있음.
- **근본 원인**: Android 11(API 30)+ 패키지 가시성 제한 때문에 `AndroidManifest.xml`에 `<queries>` 선언이 없으면 `PackageManager.queryIntentActivities()`가 자기 앱 외에는 숨깁니다.
- **진단 방법**: `AndroidManifest.xml`에 `ACTION_MAIN + CATEGORY_LAUNCHER` `<queries>` 블록이 있는지 확인.
- **해결 방법**:
  ```xml
  <queries>
      <intent>
          <action android:name="android.intent.action.MAIN" />
          <category android:name="android.intent.category.LAUNCHER" />
      </intent>
  </queries>
  ```
  (`QUERY_ALL_PACKAGES`는 Play 스토어 심사 반려 사유가 되므로 사용하지 않습니다.)

---

## 6. 물어뜯기 등장 효과(`BITE_OPEN`)가 검은 사각형으로 보이거나 화면이 안 뚫림
- **증상**: `PorterDuff.Mode.CLEAR` 영역이 투명하게 뚫리지 않고 검은색으로 칠해짐.
- **근본 원인**: 하드웨어 가속 Canvas에서 별도 오프스크린 레이어(`saveLayer`)나 소프트웨어 레이어(`LAYER_TYPE_SOFTWARE`) 없이 `Mode.CLEAR`를 그리면 백버퍼 알파가 검은색으로 합성됩니다.
- **진단 방법**: `EffectOverlayView` 초기화 코드에 `setLayerType(LAYER_TYPE_SOFTWARE, null)` 및 `canvas.saveLayer(...)` 호출 여부 확인.
- **해결 방법**: `EffectOverlayView`에서 `LAYER_TYPE_SOFTWARE` + `saveLayer()` 안에서 커버 사각형을 그린 뒤 `clearPaint`로 이빨 자국 `Path`를 파내고 `restoreToCount()`로 복원합니다.

---

## 7. Galaxy Z Fold 접기/펼치기 시 고양이가 화면 밖으로 사라지거나 크기가 어색함
- **증상**: 메인 화면(펼침) 우측 하단에 있던 고양이가 폰을 접어 커버 화면으로 전환하면 보이지 않음.
- **근본 원인**: 메인 화면 좌표(예: `x = 1600px`)가 좁은 커버 화면 폭(예: `900px`)을 초과한 상태로 남아 있기 때문입니다.
- **진단 방법**:
  ```bash
  adb shell wm size
  adb shell wm density
  ```
- **해결 방법**:
  - `PetOverlayService`에 `DisplayManager.DisplayListener`와 `onConfigurationChanged()`를 모두 등록해 디스플레이 전환을 즉시 감지.
  - `OverlayManager.onDisplayMetricsChanged()`에서 `windowManager.currentWindowMetrics`로 새 안전 영역과 `dp -> px` 크기를 다시 계산해 `x, y`를 클램핑.
  - 커버 화면에서 숨기고 싶다면 설정의 **폴드 바깥화면(커버 디스플레이)에서도 표시**를 OFF로 전환.

---

## 8. 화면을 껐는데도 백그라운드 배터리가 빠르게 소모됨
- **증상**: 스마트폰을 주머니에 넣어두었는데 배터리 사용량 상위에 앱이 올라감.
- **근본 원인**: 화면이 꺼져(`ACTION_SCREEN_OFF`) 보이지 않는 상태에서도 애니메이션 `Handler` 루프와 `UsageStatsManager` 폴링이 계속 돌아가고 있음.
- **진단 방법**:
  ```bash
  adb shell dumpsys batterystats --charged com.pocketmischief.app
  ```
- **해결 방법**: `ACTION_SCREEN_OFF` 수신 시 `stopLoops()`로 프레임·폴링 콜백을 모두 제거하고 Layer-2 이펙트도 정리하며, `ACTION_SCREEN_ON` 시에만 재개합니다. (Samsung One UI에서는 앱이 강제 절전으로 죽지 않도록 필요 시 설정 > 배터리 > 백그라운드 사용 제한에서 예외 등록 가능)

---

## 9. Gradle 빌드 오류 (JDK 버전 / Android SDK 라이선스)
- **증상**: `Unsupported class file major version` 또는 `Failed to install the following Android SDK packages as some licences have not been accepted`.
- **근본 원인**: AGP 8.7.x는 JDK 17 이상을 요구하며, CLI 환경에서는 `sdkmanager --licenses` 동의가 필요합니다.
- **해결 방법**:
  ```bash
  export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64  # 또는 JDK 17
  export ANDROID_HOME=/home/box/android-sdk
  yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --licenses
  cd AndroidProject && gradle assembleDebug
  ```

---

## 10. (v1.1.0 실기기 사례) 앱 사용 기록 권한을 켰는데 홈·자기 화면에서도 고양이가 안 나옴
- **증상**: `PACKAGE_USAGE_STATS`를 허용하자 바탕화면(홈)과 Pocket Mischief 설정 화면에서도 고양이가 사라지고, "항상 표시" 토글을 눌러도 반응이 없음.
- **근본 원인**:
  1. v1.0.0에서는 `alwaysShowMode`가 "Usage 권한이 없을 때만 동작하는 폴백"으로 묶여 있어, 권한을 켜는 순간 `allowedAppPackages` 체크 분기로 강제 진입했습니다.
  2. `AppUsageDetector` 초기 조회 범위가 짧아 앱 전환 직후가 아니면 `null`을 반환하는 경우가 있었습니다.
- **해결 방법 (v1.1.0)**:
  - `alwaysShowMode`("모든 화면에서 항상 표시")를 권한 유무와 완전히 분리해, ON이면 홈·설정 화면·모든 앱에서 무조건 표시되도록 수정.
  - `AppUsageDetector`에 5분 초기 탐색 + `queryUsageStats(INTERVAL_DAILY)` 폴백 추가.

---

## 11. (v1.1.0 실기기 사례) Galaxy Z Flip 바깥화면(Flex Window)에 고양이가 안 보임
- **증상**: Z Fold용 `WindowMetrics` 리사이즈 대응만 넣었더니 Z Flip을 접었을 때 바깥화면에 고양이가 표시되지 않음.
- **근본 원인**: Galaxy Z Fold는 `Display 0`의 크기만 바뀌지만, **Galaxy Z Flip의 Flex Window는 별도의 세컨더리 디스플레이(`displayId != Display.DEFAULT_DISPLAY`)**입니다. 또한 폰을 접으면 `ACTION_SCREEN_OFF`가 발생해 메인 루프가 멈출 수 있습니다.
- **진단 방법**:
  ```bash
  adb shell dumpsys display | grep -E "DisplayDeviceInfo|mDisplayId|mState"
  adb logcat -s PocketMischiefOverlay:I PocketMischiefOverlay:W
  ```
- **해결 방법 (v1.1.0)**:
  - `DisplayManager.displays`에서 세컨더리 디스플레이를 찾아 `createWindowContext(secondaryDisplay, TYPE_APPLICATION_OVERLAY, null)`로 `64dp x 64dp` 전용 오버레이 부착.
  - 커버 오버레이가 활성화된 동안에는 내부 화면이 꺼져도 프레임 루프를 유지하도록 수정.
  - **Samsung One UI 참고 사항**: 일부 One UI 빌드에서는 OS 보안 정책상 잠긴 커버 화면/기본 위젯 위에 서드파티 `TYPE_APPLICATION_OVERLAY` 부착을 제한할 수 있습니다(`logcat`에 `PocketMischiefOverlay:W`로 표시). 이 경우 Good Lock > MultiStar(I ♡ Galaxy Foldable) 커버 런처 환경이나 커버 잠금 해제 상태에서 테스트하면 동작을 확인할 수 있습니다.

---

## 12. (v1.1.0 실기기 사례) 최근 앱 목록에서 닫았는데도 고양이가 계속 남아 있음
- **증상**: 최근 앱(멀티태스킹) 화면에서 Pocket Mischief를 위로 스와이프해 닫았는데도 고양이와 상단 알림이 사라지지 않음.
- **근본 원인**: 서비스가 `START_STICKY`로 동작하고 `android:stopWithTask="true"` 및 `onTaskRemoved()` 정리가 없어 OS가 서비스를 유지/재시작함.
- **해결 방법 (v1.1.0)**: `AndroidManifest.xml`에 `android:stopWithTask="true"`, `onStartCommand()` 반환값 `START_NOT_STICKY`, `onTaskRemoved()`에서 모든 오버레이 제거 + `stopForeground(STOP_FOREGROUND_REMOVE)` + `stopSelf()` 구현.

---

## 13. (v1.1.0) 실제 앱 아이콘 던지기 클릭 차단 / 앱 상단 벽타기가 기본 모드로만 동작할 때
- **증상**: 아이콘 던지기 시 실제 앱 아이콘 대신 주황색 "APP" 아이콘이 날아가거나, 벽타기 시 앱 툴바가 아닌 상태바 맨 위로만 올라감.
- **근본 원인**: 선택 권한인 **화면 인식 권한 (접근성)**(`PetAccessibilityService`)이 아직 켜지지 않았음.
- **해결 방법**:
  1. 앱 내 **화면 인식 권한 (접근성) [선택]** → `설정` → 설치된 앱 → **Pocket Mischief 화면 인식** ON.
  2. Android 13+에서 사이드로드 APK의 접근성 토글이 "제한된 설정"으로 비활성화되어 있다면: Android 설정 > 앱 > Pocket Mischief > 우측 상단 점 3개(⋮) > **제한된 설정 허용**을 먼저 누른 뒤 접근성에서 켜면 됩니다.

---

## 14. (v1.2.0) 고양이가 정리된 앱 아이콘 위에 안 올라가고 바닥으로만 떨어질 때
- **증상**: 중력·기울기·흔들기는 잘 되는데 홈 화면 앱 아이콘이나 앱 카드 위를 그냥 통과해서 맨 아래 바닥으로 떨어짐.
- **근본 원인**:
  1. **화면 인식 권한 (접근성)**(`PetAccessibilityService`)이 꺼져 있어 발판(`PlatformLedge`) 좌표가 비어 있거나,
  2. 설정에서 **정리된 앱 아이콘/UI 위 올라타기 (발판 인식)** 스위치가 OFF인 경우.
- **해결 방법**:
  - 접근성에서 **Pocket Mischief 화면 인식**을 켜고(사이드로드 APK는 앱 정보 ⋮ > **제한된 설정 허용** 먼저), **정리된 앱 아이콘/UI 위 올라타기** 스위치를 ON으로 확인하세요.

---

## 15. (v1.2.0) 폰을 평평하게 들고 있는데 고양이가 한쪽으로 자꾸 미끄러지거나, 흔들어도 안 떨어질 때
- **증상**: 미세한 기울기에도 미끄러지거나, 약하게 흔들었을 때 발판에서 떨어지지 않음.
- **근본 원인**: 기기별 센서 캘리브레이션 편차 및 `PetPhysicsEngine.TILT_DEADZONE`(`1.45 m/s²`), `SHAKE_THRESHOLD_MS2`(`13.5 m/s²`) 임계값 특성.
- **해결 방법**:
  - 폰을 약 15~20도 이상 좌우로 기울이면 데드존을 넘어 자연스럽게 미끄러집니다.
  - 흔들기는 손목 스냅으로 짧고 빠르게 한 번 흔들면 `13.5 m/s²`를 넘어 즉시 발판에서 튕겨 나갑니다.
  - 정적인 모드(중력 없이 자유롭게 떠다니는 기존 방식)를 원하면 **중력 · 기울기 · 흔들기 물리 엔진** 스위치를 OFF로 전환하세요.

---

## 16. (v1.2.1 실기기 사례) 중력 물리 + 접근성 실행 시 기기 전체가 버벅이고(랙) 고양이가 벽에 옆으로 부딪힘
- **증상**: 중력 물리 엔진과 접근성 서비스를 켠 상태에서 화면을 돌리거나 스크롤할 때 랙이 걸리고, 폰을 옆으로 돌리면 고양이가 발을 돌리지 못한 채 벽에 부딪힘.
- **근본 원인**:
  1. 33ms 물리 루프마다 `windowManager.currentWindowMetrics`, 센서 이벤트(`SENSOR_DELAY_GAME`)마다 `display.rotation` Binder IPC가 반복 호출됨.
  2. 정지 상태에서도 `updateViewLayout()`이 호출되고, `AccessibilityService`가 빠른 스크롤 중 자기 앱/시스템 이벤트를 과도하게 순회함.
  3. 기존 물리 엔진이 바닥(`BOTTOM`) 착지만 처리해 좌/우/천장 벽면 회전 착지가 없었음.
- **해결 방법 (v1.2.1)**:
  - `cachedSafeBounds`·`cachedDisplayRotation` 캐싱, `SENSOR_DELAY_UI`, 정지 시 fast-path 스킵, `PetAccessibilityService` 자기 패키지 무시 + 600ms 디바운스 + depth 10 / 120 노드 제한.
  - `LandingSurface(BOTTOM/LEFT/RIGHT/TOP)` 기반 **4면 고양이 착지 반사**(틱당 28° 최단 각도 선행 회전) 구현.

---

## 17. (v1.5.0) v1.5.0 랙 원인과 해결
- **증상**: v1.5.0 설치 후 고양이가 떠 있는 동안 화면 전환·스크롤·타이핑 시 기기 전체가 버벅이고, 고양이 애니메이션이 1초 간격으로 살짝 끊기듯 넘어감.
- **근본 원인 (코드 분석)**:
  1. `OverlayManager.computeWindowSizeForPlayer()`가 **현재 애니메이션의 프레임 크기·회전 여부·말풍선 여부**로 창 크기를 계산했습니다. 상태가 바뀔 때마다(`onStateChanged`), 회전이 1°를 넘나들 때(물리 틱), 배보이기 시작·종료 때 창 크기가 바뀌고 하단 중앙 기준으로 위치가 다시 잡혔습니다. 창 크기 변경은 위치 이동보다 비싼 작업(재배치 + 서피스 재할당)입니다.
  2. `PetOverlayService.startLoopsIfNeeded()`가 1초 주기 사용 앱 폴링(`evaluateAppVisibility()` → `applyVisibilityAndLoops()`)마다 호출되면서, 매번 `frameRunnable`/`physicsRunnable`을 취소하고 `handler.post()`로 즉시 다시 실행했습니다. 1초마다 애니메이션 프레임이 한 번 더 진행되고 물리 스텝이 한 번 더 돌았습니다.
  3. `DisplayManager.DisplayListener.onDisplayChanged()` → `refreshFoldDisplayState()` → `onDisplayMetricsChanged()`가 화면 영역이 그대로여도 매번 `updateViewLayout()`과 `invalidate()`를 호출했습니다.
  4. (full) `PetAccessibilityService.refreshLauncherMap()`이 2분마다 `getInstalledLauncherApps()`로 **설치된 모든 런처 앱의 아이콘까지** 메인 스레드에서 불러왔습니다. 또한 타이핑 이벤트(`TYPE_VIEW_TEXT_CHANGED`)마다 최대 220노드 트리 탐색이 예약되었고, 탐색 간격은 600ms였습니다.
  5. `AppUsageDetector.queryUsageForeground()`는 현재 앱 캐시가 비어 있으면 매 폴링마다 최근 6시간 이벤트를 다시 읽었고, `hasUsageStatsPermission()`은 폴링마다 AppOps를 조회했습니다.
  6. `AnimationPlayer`가 별칭 애니메이션 6개의 스트립을 중복 디코딩했고, `PetOverlayView.onDraw()`가 말풍선·얼굴이 있을 때 프레임마다 `RectF`/`Rect`를 새로 만들었습니다.
- **해결 방법 (v1.5.1)**:
  - 캐릭터·디스플레이별 **고정 창 크기**(모든 애니메이션의 최대 크기 + 회전 정사각 + 말풍선 여유)로 실행 중 창 크기 변경 제거.
  - 루프별 "게시됨" 플래그로 이미 실행 중인 루프는 재시작하지 않음. 일시정지·화면 꺼짐 시 모두 중지.
  - 디스플레이 콜백은 영역·크기·위치가 실제로 바뀐 경우에만 레이아웃 갱신.
  - 정지 상태 물리 틱 66ms(약 15fps), 이동·공중·회전·바닥 산책/점프 중에는 33ms 유지.
  - 접근성 탐색 800ms, 타이핑 이벤트는 탐색 제외, 일시정지·화면 꺼짐 중 탐색 중지, 런처 목록은 라벨만 조회, 부모 노드 정리.
  - 사용 기록은 첫 조회 이후 증분 조회, 권한 확인 5초 캐시.
  - 별칭 스트립 공유, `onDraw` 할당 제거.
- **기기에서 확인할 것**:
  - 그래도 버벅이면 삼성 **설정 → 배터리 → 백그라운드 사용 제한**에서 Pocket Mischief가 "절전 앱"에 들어가 있지 않은지, 개발자 옵션의 애니메이션 배율이 1x인지 확인.
  - 고정 창은 가장 큰 포즈 기준이라 투명한 창 영역이 이전보다 넓습니다. 고양이 주변 빈 곳을 눌렀을 때 아래 앱이 눌리지 않으면 이 때문입니다.


---

## 13. 폰을 바닥에 눕혀두거나 살짝 기울였을 때 고양이가 빙글빙글 돎
- **증상**: 책상이나 바닥에 폰을 올려두거나 45° 부근으로 들었을 때 중력 방향이 미세하게 흔들리며 고양이가 좌/우/바닥으로 계속 회전함.
- **근본 원인**: 원시 중력 센서 노이즈와 경계선(45°) 히스테리시스 부족.
- **해결 방법 (v1.6.0)**:
  - `PetPhysicsEngine`에 중력 로우패스 필터(`alpha = 0.15`)를 적용.
  - 바닥 평평 모드: 수평 기울기 `25°` 미만 `400ms` 유지 시 진입, `35°` 초과 시에만 해제.
  - 벽 방향 전환: 45° 경계에서 `±20°` 여유를 넘어 `500ms` 이상 유지될 때만 전환하고 회전은 부드럽게 이징 처리.
  - Z 플립 커버 화면 전환 시 활성 디스플레이 회전(`Display.rotation`)을 다시 읽고 필터를 초기화(`resetFilter()`).

---

## 14. 츄르 상점 버튼이 비활성화되어 있거나 가격이 불러와지지 않음
- **증상**: 뽑기 탭의 츄르 상점에서 구매 버튼이 비활성화되거나 "가격 불러오는 중" / "(예정)"으로 표시됨.
- **근본 원인**:
  1. 직접 설치용 `full` 플레이버(`ENABLE_BILLING = false`)를 설치한 경우 Google Play 결제가 의도적으로 비활성화됨.
  2. `play` 플레이버라도 Play Console에 인앱 상품(`churu_300`, `churu_1000`, `churu_3000`)이 등록·활성화되지 않았거나 Play 스토어 테스트 트랙을 통해 설치하지 않은 경우 `ProductDetails`가 반환되지 않음.
- **해결 방법**:
  - `docs/PLAY_BILLING_SETUP.md` 절차를 따라 Play Console 판매자 계정 설정, 3종 인앱 상품 생성, 내부 테스트 트랙 업로드 및 라이선스 테스터 계정을 통해 설치 후 테스트.

---

## 18. Play Console에서 "Billing 7.x" 관련 경고와 함께 AAB 업로드가 거부됨
- **증상**: `v1.6.0`(`billing-ktx:7.1.1`) AAB를 업로드하면 Google Play Billing Library 버전이 오래되었다는 오류로 업로드·출시가 막힘.
- **근본 원인**: Google Play는 Billing Library 7.x로 빌드한 신규 앱·업데이트 제출을 2026-08-31(연장 기한 2026-11-01)까지만 허용했고, 이후에는 8 이상(권장 최신 9.x)이 필요함.
- **해결 방법 (v1.6.1)**:
  - `billing-ktx`를 `7.1.1` → `9.2.1`로 업그레이드.
  - `queryProductDetailsAsync()` 콜백을 `QueryProductDetailsResult`로 변경하고 `unfetchedProductList` 처리 추가.
  - 가격 표시는 `oneTimePurchaseOfferDetailsList` 우선, 기존 `oneTimePurchaseOfferDetails` 대체 사용.
  - `enableAutoServiceReconnection()` 활성화, Kotlin Gradle 플러그인 `2.3.21`로 상향.
  - `versionCode 12` / `versionName 1.6.1`로 올린 `PocketMischief-v1.6.1-play-release.aab`를 업로드. `v1.6.0`(`versionCode 11`) AAB는 업로드하지 않음.
