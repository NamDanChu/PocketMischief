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
