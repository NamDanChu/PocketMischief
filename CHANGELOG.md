# Changelog — Pocket Mischief

유튜브 개발기 및 버전 추적을 위해 각 버전의 **변경 내용**과 **설계 이유(Why)**를 함께 정리했습니다.

---

## v1.0.0
### 추가 및 검증
- `README.md`, `CHANGELOG.md`, `TROUBLESHOOTING.md` 작성
- Android SDK API 35 + Gradle 8.9 + AGP 8.7.2 + Kotlin 2.0.21 환경에서 `assembleDebug` 클린 빌드 검증

---

## v0.4.0 — 2-레이어 임시 풀스크린 이펙트 오버레이
### 변경 내용
- `overlay/EffectOverlayView.kt` 신규 구현
  - `BITE_OPEN`: 오프스크린 `saveLayer` 위에 `PorterDuff.Mode.CLEAR`로 화면 하단부터 상단으로 6단계 지그재그 이빨 자국을 뜯어내며 고양이 `bite` 스프라이트·부스러기·만화 효과음("앙!", "와그작!") 연출
  - `THROW_ICON`: 고양이 위치에서 포물선 회전 궤적으로 가짜 앱 아이콘 투척
  - `PEEK_BUBBLE`: 96dp 캐릭터 창 바깥에 둥근 말풍선 출력 후 페이드아웃
- `OverlayManager.showLayer2Effect() / removeLayer2Effect()` 추가
- `MainActivity` 미리보기 버튼(`물어뜯기`, `아이콘 던지기`, `말풍선`) 연결

### 왜 이렇게 설계했는가? (Why)
- 캐릭터를 `96dp x 96dp` 작은 창에 두면 다른 앱의 터치를 방해하지 않지만, 아이콘 던지기나 말풍선·화면 전체 물어뜯기 연출은 작은 창 경계에서 잘립니다.
- 반대로 평소부터 풀스크린 오버레이를 띄우면 터치 통과·성능·시스템 제스처 충돌 위험이 커집니다.
- 따라서 **연출이 재생되는 1~2초 동안만 `FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE` 풀스크린 창(Layer 2)을 잠깐 올리고 끝나자마자 `removeView()`로 제거하는 2-레이어 구조**가 가장 깔끔하고 안전합니다.

---

## v0.3.0 — 설정 우선 UI, 캐릭터 선택, 나올 앱 선택기, 선택적 UsageStats
### 변경 내용
- `MainActivity.kt` 및 4개 XML 레이아웃(`activity_main.xml`, `item_character_card.xml`, `dialog_app_picker.xml`, `item_app_picker.xml`) 구현
- 권한 카드 UI 분리: `오버레이 [필수]`, `앱 사용 기록 [선택]`, `알림 [선택]`
- `<queries>` 기반 검색 가능한 런처 앱 선택 다이얼로그 구현 (**선택된 앱이 0개이면 캐릭터 미표시**)
- `AppUsageDetector.kt` 폴링 연동 (마지막 `ACTIVITY_RESUMED` 패키지명 캐싱) + 권한 미허용 시 "앱 감지 없이 항상 표시 (기본 모드)" 토글
- 장난 감도 3단계(`순함 / 보통 / 심함`) 및 `ACTION_SETTINGS_UPDATED` 실시간 반영

### 왜 이렇게 설계했는가? (Why)
- `QUERY_ALL_PACKAGES` 권한은 Google Play 스토어 심사가 매우 까다로우므로, `ACTION_MAIN + CATEGORY_LAUNCHER` `<queries>`만으로 런처 앱 목록을 안전하게 조회했습니다.
- `UsageStatsManager.queryEvents()`는 앱 전환이 없는 구간에서 빈 결과를 반환하므로, 마지막 포그라운드 패키지명을 캐싱하지 않으면 5초마다 고양이가 깜빡이며 사라집니다.
- `PACKAGE_USAGE_STATS`를 필수 권한으로 막으면 첫 실행 이탈률이 높아지므로 선택 권한으로 분리하고 기본 모드를 제공했습니다.

---

## v0.2.0 — 드래그/탭 분리, 프레임 루프 최적화, 화면 꺼짐 절전, Fold 커버 화면 대응
### 변경 내용
- `PetOverlayView.kt`: `event.rawX / rawY`와 `ViewConfiguration.scaledTouchSlop` 기반 드래그/탭 판별
- `CharacterController.kt`: `idle / walk / jump / loaf / sleep / angry / dragged / peek` 자율 행동 상태 머신
- `PetOverlayService.kt`: `ACTION_SCREEN_OFF / ACTION_SCREEN_ON` 브로드캐스트 리시버로 절전 처리
- `OverlayManager.kt` + `PetOverlayService.kt`: `DisplayManager.DisplayListener` + `onConfigurationChanged` + `WindowMetrics` 기반 좌표 클램핑 및 Galaxy Z Fold 바깥화면(커버 디스플레이) 감지·토글 지원

### 왜 이렇게 설계했는가? (Why)
- `onDraw()` 안에서 무조건 `invalidate()`를 호출하면 60~120Hz로 GPU를 소모하므로, `animations.json`의 `fps`(4~14fps) 간격에 맞춘 `Handler` 루프가 배터리를 크게 아낍니다.
- `WindowManager` 오버레이는 이동하는 동안 뷰 로컬 좌표(`event.x/y`)가 계속 흔들리므로 반드시 스크린 절대 좌표(`rawX/rawY`)와 `scaledTouchSlop`을 써야 떨림 없이 끌립니다.
- Galaxy Z Fold처럼 화면을 접고 펼칠 때 해상도와 인셋이 즉시 변하므로, `WindowMetrics`로 안전 영역을 다시 계산하고 클램핑하지 않으면 고양이가 화면 밖으로 사라집니다.

---

## v0.1.0 — 프로젝트 스캐폴딩, 3종 고양이 스프라이트, Android 14/15 Foreground Service
### 변경 내용
- Gradle Kotlin DSL(`compileSdk 35`, `targetSdk 35`, `minSdk 26`) 프로젝트 구성
- `generate_sprites.py`로 3종 고양이(`cat_momo`, `cat_luna`, `cat_coco`) x 9종 애니메이션(128x128 PNG 스트립) + `animations.json` 생성
- `AnimationPlayer.kt` 스프라이트 슬라이싱 및 JSON 로더 구현
- `PetOverlayService.kt`: Android 14/15+ 필수 `FOREGROUND_SERVICE_TYPE_SPECIAL_USE` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` 선언, 상단 알림 `일시정지 / 종료` 액션 버튼

### 왜 이렇게 설계했는가? (Why)
- Android 14(API 34)+부터는 `foregroundServiceType`과 `startForeground()` 타입 인자가 빠지면 서비스 시작 직후 `MissingForegroundServiceTypeException`으로 크래시합니다.
- 초기부터 알림에 일시정지/종료 버튼을 넣어두면 오버레이가 방해될 때 앱을 열지 않고도 1초 만에 끌 수 있고, OS의 백그라운드 유지에도 유리합니다.
