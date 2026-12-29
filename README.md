# Pocket Mischief (Android Virtual Pet Overlay)

스마트폰의 다른 앱 위에 2D 고양이 캐릭터가 상주하며 돌아다니고, 드래그·터치에 반응하고, 지정한 앱을 켤 때 **아래에서부터 입으로 물어뜯어 여는 연출**까지 보여주는 Android Native Kotlin 가상 펫 앱입니다.

![Sprite Preview](sprite_preview.png)

## 핵심 설계 원칙

> **Unity(또는 스프라이트 제작 툴)는 캐릭터 리소스를 만들고, Android Native(Kotlin + Canvas)는 스마트폰 화면을 제어한다.**

- Unity 엔진 전체를 백그라운드 오버레이에 띄우지 않고, `PNG Sprite Sheet + animations.json` 규격으로 분리해 메모리·배터리·백그라운드 안정성을 확보했습니다.
- 접근성 서비스(`AccessibilityService`)에 의존하지 않고, 필수 권한인 `SYSTEM_ALERT_WINDOW`와 선택 권한인 `PACKAGE_USAGE_STATS` 조합으로 Google Play 정책에 안전한 구조를 선택했습니다.

## 주요 기능

- **Android 14·15+ 완벽 대응**: `foregroundServiceType="specialUse"` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` 선언, 상단 알림에 **일시정지 / 재개 / 종료** 제어 버튼 제공.
- **2-레이어 오버레이 아키텍처**:
  - **Layer 1 (`PetOverlayView`)**: `96dp x 96dp` 작은 터치 가능 창. `event.rawX / rawY`와 `ViewConfiguration.scaledTouchSlop`으로 떨림 없는 드래그/탭 분리, `animations.json`의 `fps` 기반 `Handler` 프레임 루프.
  - **Layer 2 (`EffectOverlayView`)**: 연출이 실행될 때만 잠깐 추가했다가 끝나면 즉시 제거하는 투명 풀스크린(`FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`) 이펙트 창.
    - **물어뜯기 등장 효과 (`BITE_OPEN`)**: 선택한 앱 실행 시 아래에서부터 지그재그 이빨 자국(`PorterDuff.Mode.CLEAR`)으로 화면을 물어뜯어 열며 고양이가 올라오는 연출
    - **앱 아이콘 던지기 (`THROW_ICON`)**: 가짜 앱 아이콘이 포물선을 그리며 회전해 날아가는 연출
    - **채팅 훔쳐보기 말풍선 (`PEEK_BUBBLE`)**: 캐릭터 창 밖으로 뻗어 나가는 말풍선 연출
- **절전 & 폴더블(Galaxy Z Fold) 대응**:
  - `ACTION_SCREEN_OFF / ACTION_SCREEN_ON` 리시버로 화면 꺼짐 시 애니메이션·앱 감지 폴링 즉시 정지.
  - `DisplayManager.DisplayListener` + `onConfigurationChanged` + `WindowMetrics`로 접기/펼치기·회전 시 좌표 클램핑 및 바깥화면(커버 디스플레이) 표시 ON/OFF 지원.
- **설정 우선 UI (`MainActivity`)**:
  - 3종 고양이 캐릭터 선택(`치즈냥 모모`, `턱시도냥 루나`, `삼색냥 코코`)
  - 나올 앱 선택(`<queries>` 기반 런처 앱 목록, **미선택 시 캐릭터 미표시**) + 앱 사용 기록 권한 없이 바로 쓰는 기본 모드 토글
  - 장난 감도 3단계(`순함 / 보통 / 심함`) & 이펙트 즉시 미리보기 버튼

## 버전 히스토리

| 태그 | 핵심 내용 |
|---|---|
| `v0.1.0` | 프로젝트 스캐폴딩, 3종 고양이 스프라이트 + `animations.json`, Android 14/15 `specialUse` Foreground Service + 일시정지/종료 알림 |
| `v0.2.0` | `rawX/rawY + scaledTouchSlop` 드래그/탭 분리, fps 기반 루프, `ACTION_SCREEN_OFF/ON` 절전, Galaxy Z Fold 커버 화면 대응 |
| `v0.3.0` | 설정 우선 `MainActivity`, 캐릭터 선택, 나올 앱 선택기(`<queries>`, 미선택 시 미표시), 선택적 `PACKAGE_USAGE_STATS`, 장난 감도 |
| `v0.4.0` | 2-레이어 임시 풀스크린 `EffectOverlayView` (물어뜯기 등장, 아이콘 던지기, 말풍선) + 미리보기 버튼 |
| `v1.0.0` | `README.md`, `CHANGELOG.md`, `TROUBLESHOOTING.md` 문서화 및 Gradle `assembleDebug` 빌드 검증 완료 |
| `v1.1.0` | 모든 화면 항상 표시 & UsageStats 수정, Galaxy Z Flip 바깥화면(세컨더리 디스플레이), 접근성 실제 아이콘 던지기+6초 클릭 차단, 최근 앱 스와이프 완전 종료, 앱 상단 벽타기 |
| `v1.2.0` | 2D 중력·좌우 기울기·흔들기 물리 엔진(`SensorManager`) 및 정리된 앱 아이콘/UI 발판 올라타기 |
| `v1.2.1` | Binder IPC 캐싱·`SENSOR_DELAY_UI`·접근성 600ms 디바운스 랙 최적화, 4면 고양이 착지 반사(Cat Righting Reflex), 앱 정보 바로가기 |
| `v1.3.0` | Google Play 심사 통과용 `play` 플레이버(접근성 완전 제거) / `full` 플레이버 분리 및 서명된 Release `.aab` 빌드 구성 |
| `v1.3.1` | Play Console 패키지명 `com.namdanchu.ihavecat` 적용 |
| `v1.3.2` | Google Play 타겟 API 36 대응 (`compileSdk`/`targetSdk` 36) |
| `v1.4.0` | 치즈냥 모모 13종 2D 픽셀 스프라이트 전면 교체(10프레임 자연스러운 보행, 비율 보존 렌더링), 채팅 중 배보이기(`show_belly`) 방해 장난 추가 |
| `v1.5.0` | 루나·코코 13종 2D 픽셀 스프라이트, 앱·화면 인식 보강, 바닥 모드 앱 점프·산책, Z Flip 커버 화면 동적 재바인딩, 13종 애니메이션 표시 크기 통일 |
| `v1.5.1` | 랙 최적화: 오버레이 창 크기 고정, 1초마다 루프 재시작 제거, 디스플레이 콜백 불필요 레이아웃 갱신 제거, 휴식 시 물리 15fps, 접근성 탐색 800ms·타이핑 이벤트 탐색 제외·런처 아이콘 디코딩 제거, 사용 기록 증분 조회 |
| `v1.6.0` | 츄르 포인트 지갑(시간·쓰다듬기 적립), 펫 스킨 뽑기(확률표 공개·중복 환급), Google Play 인앱 결제(`churu_300/1000/3000`), 기울기 LPF+히스테리시스(바닥 25°/35°·벽 ±20°/500ms), 가장자리 빠른 패널 + 빠른 설정 타일, 1×1 바탕화면 위젯, 4탭 Material 3 UI 리디자인 |
| `v1.6.1` | Google Play Billing Library `billing-ktx:7.1.1` → `9.2.1` 업그레이드(7.x 제출 기한 경과로 업로드 거부 대응), `QueryProductDetailsResult`·일회성 오퍼 목록 대응, 자동 서비스 재연결, Kotlin 플러그인 2.3.21 |

## 빌드 방법

```bash
cd AndroidProject
# Google Play 심사 통과용 (접근성 완전 제거) Release AAB 빌드:
gradle bundlePlayRelease
# 출력: AndroidProject/app/build/outputs/bundle/playRelease/app-play-release.aab

# 전체 기능(접근성 기반 실제 아이콘 클릭 차단·앱 발판 포함) Debug APK 빌드:
gradle assembleFullDebug
# 출력: AndroidProject/app/build/outputs/apk/full/debug/app-full-debug.apk
```

## 캐릭터 리소스 교체 방법 (Unity / Aseprite 연동)

`AndroidProject/app/src/main/assets/characters/<character_id>/` 폴더에 128x128 가로 스트립 PNG와 `animations.json`을 넣으면 Android 코드 수정 없이 캐릭터를 교체할 수 있습니다.
