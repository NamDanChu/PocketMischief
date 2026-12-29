# Changelog — Pocket Mischief

유튜브 개발기 및 버전 추적을 위해 각 버전의 **변경 내용**과 **설계 이유(Why)**를 함께 정리했습니다.

---

## v1.6.1 — Google Play Billing Library 9.2.1 업그레이드
### 변경 내용
- **Play Billing Library `billing-ktx:7.1.1` → `9.2.1`**:
  - `queryProductDetailsAsync()` 콜백을 `QueryProductDetailsResult` 기반으로 변경하고, 조회하지 못한 상품(`unfetchedProductList`)은 로그로 남기며 구매 버튼 비활성·대체 가격 표시를 유지.
  - 일회성 상품 가격은 `oneTimePurchaseOfferDetailsList`(기본 구매 옵션 우선)에서 읽고, 없으면 기존 `oneTimePurchaseOfferDetails`로 대체. 결제 창 실행 시 표시한 가격의 오퍼 토큰(`offerToken`)을 전달.
  - `enableAutoServiceReconnection()` 활성화, 연결 중 중복 `startConnection()` 방지 플래그 추가.
  - 9.2.1에서 deprecated된 `Purchase.getProducts()`/`getQuantity()` 대신 `Purchase.getProductsList()` 사용(비어 있으면 기존 값으로 대체).
  - 잔액 부족(`PAYMENT_DECLINED_DUE_TO_INSUFFICIENT_FUNDS`) 하위 응답 코드와 `BILLING_UNAVAILABLE`에 대한 안내 문구 추가.
  - 결제 동작은 동일: `purchaseToken`당 1회 지급, 소비(`consumeAsync`), 대기(PENDING) 결제 처리, 연결·재개 시 복원, `full` 플레이버 결제 비활성.
- **빌드 도구**: `billing-ktx` 9.x가 Kotlin 2.2 메타데이터/`kotlin-stdlib 2.3.0`을 요구해 Kotlin Gradle 플러그인 `2.0.21` → `2.3.21`, `jvmTarget` 설정을 `compilerOptions` DSL로 이전.
- **버전 상향**: `versionCode = 12`, `versionName = "1.6.1"`.
### 설계 이유 (Why)
- Google Play는 Billing Library 7.x로 빌드한 신규 앱·업데이트 제출을 2026-08-31(연장 2026-11-01)까지만 허용해, `v1.6.0` AAB 업로드가 막혔기 때문입니다.

---

## v1.6.0 — 츄르 포인트·펫 뽑기·Play 결제·기울기 히스테리시스·가장자리 패널·1×1 위젯·4탭 UI
### 변경 내용
- **츄르 포인트 지갑 (`ChuruWallet`)**:
  - 화면 위 고양이가 활성 상태(실행 중·일시정지 아님·화면 켜짐)로 1시간 누적될 때마다 `+30 츄르` 자동 적립 (기존 1초 폴링 틱 재사용, 15초마다 영속 저장).
  - 쓰다듬기(오버레이 탭·배보이기 탭·위젯 탭) 시 `+1 츄르` 지급 (로컬 날짜 기준 하루 최대 20회).
  - 홈 탭과 가장자리 패널에서 현재 츄르 잔액과 "다음 츄르까지 남은 시간" 확인 가능.
- **펫 스킨 뽑기 (`GachaEngine`) & 신규 스킨 6종 (`CharacterRegistry`)**:
  - 1회 100츄르 / 10회 1,000츄르 뽑기, 확률(일반 70% / 레어 25% / 전설 5%, 등급 내 균등), 중복 환급(20 / 40 / 100츄르).
  - 기본 3종(`cat_momo`, `cat_luna`, `cat_coco`) 무료 보유 + 신규 6종(`skin_gray` 회색냥, `skin_white` 흰냥, `skin_mackerel` 고등어냥, `skin_siamese` 샴냥, `skin_russianblue` 러시안블루, `skin_legend` 우주냥) 13종 2D 픽셀 스프라이트 탑재.
  - 국내법 및 Play 정책 준수를 위해 뽑기 화면에 등급별·개별 스킨 획득 확률표 상시 공개.
- **Google Play 인앱 결제 (`BillingManager`)**:
  - Google Play Billing Library `billing-ktx:7.1.1` 연동, 소모성 상품 3종(`churu_300`, `churu_1000`, `churu_3000`), `ProductDetails` 실시간 가격 표시, `purchaseToken` 1회 지급 보장, 미소비·대기 결제 복원.
  - `play` 플레이버에서만 결제 활성화(`ENABLE_BILLING = true`), 직접 설치용 `full` 플레이버는 안내 문구와 함께 비활성화.
  - Play Console 상품 등록·테스트 가이드(`docs/PLAY_BILLING_SETUP.md`) 추가.
- **기울기 여유 각도 및 히스테리시스 (`PetPhysicsEngine`)**:
  - 중력 센서 로우패스 필터(`alpha = 0.15`) 적용으로 미세 흔들림 제거.
  - 바닥 평평 모드: 수평 기울기 `<25°`(400ms 유지) 진입, `>35°` 해제.
  - 4면 벽 전환: 45° 경계에서 `±20°` 여유 각도 + `500ms` 유지 조건 및 부드러운 회전 이징 적용 (Z 플립 커버 화면 디스플레이 회전 축 매핑 포함).
- **가장자리 손잡이 + 사이드 패널 (`EdgePanelController`) & 빠른 설정 타일 (`PetQuickSettingsTileService`)**:
  - 화면 좌/우 가장자리에 반투명 손잡이(세로 드래그 위치 저장), 안쪽 스와이프 또는 탭으로 사이드 패널 열기(고양이 켜기/끄기, 보유 고양이 빠른 교체, 츄르 잔액·타이머, 뽑기 바로가기, 완전 종료).
  - 일시정지 상태 및 Z 플립 커버 화면에서도 유지, 설정에서 좌/우 위치 및 숨김 선택 가능, 알림창 빠른 설정 타일(`TileService`) 추가.
- **바탕화면 한 칸 위젯 (`PetHomeWidgetProvider`, `PetWidgetConfigActivity`)**:
  - 최소 1×1, 최대 4×2 크기 조절 가능한 홈 화면 위젯.
  - 배경 4종(`widget_bg_cushion`, `widget_bg_window`, `widget_bg_box`, `widget_bg_cattower`) + 보유 고양이 선택, `ViewFlipper` 경량 4프레임 애니메이션(`<150 KB`), 탭 시 반응 전환 및 `+1 츄르` 지급.
- **`MainActivity` 4탭 Material 3 UI 리디자인**:
  - 하단 내비게이션 **홈 / 뽑기 / 내 고양이 / 설정** 탭 구성, 기존 모든 설정·권한·실시간 인식 카드 보존.
- **버전 상향**: `versionCode = 11`, `versionName = "1.6.0"`.

### 왜 이렇게 설계했는가? (Why)
- 시간 적립을 기존 1초 폴링 틱에 얹고 15초 단위로 디스크에 저장해 v1.5.1에서 확보한 저부하 구조를 유지했습니다.
- 가장자리 손잡이를 고양이 창과 분리된 소형 오버레이 창으로 구현해 터치 영역 간섭을 막고 일시정지 상태에서도 즉시 다시 켤 수 있게 했습니다.
- 위젯 프레임은 96×96px 4장(`<150 KB`)으로 제한해 RemoteViews Binder 트랜잭션 한도를 안전하게 지켰습니다.

---

## v1.5.1 — 오버레이 랙(버벅임) 최적화
### 변경 내용
- **오버레이 창 크기 고정**: v1.5.0은 애니메이션이 바뀔 때마다, 그리고 회전이 1°를 넘나들 때마다 오버레이 창 크기를 다시 잡고 하단 중앙 기준으로 위치를 다시 계산했습니다. 이제 캐릭터·디스플레이마다 모든 애니메이션(회전 상태·말풍선 여유 포함)을 담을 수 있는 **하나의 고정 창 크기**를 쓰고, 실행 중에는 창 크기를 바꾸지 않습니다. 스프라이트는 그대로 하단 중앙에 같은 배율로 그려지므로 보이는 크기와 발 위치는 동일합니다.
- **1초마다 루프 재시작 제거**: 사용 앱 확인 폴링(1초)이 매번 애니메이션·물리 루프를 취소하고 즉시 다시 실행해서, 1초마다 애니메이션 프레임이 하나 더 넘어가고 물리 스텝이 한 번 더 돌았습니다. 이미 돌고 있는 루프는 그대로 두고, 켜고 끌 필요가 있을 때만 시작·중지합니다.
- **디스플레이 콜백 시 불필요한 레이아웃 갱신 제거**: 디스플레이 변경 콜백마다 `updateViewLayout()`을 호출하던 것을, 화면 영역·창 크기·위치가 실제로 바뀐 경우에만 호출하도록 변경.
- **쉬고 있을 때 물리 주기 완화**: 움직이거나 공중에 있거나 회전 중일 때는 30fps, 가만히 쉬는 상태(idle/loaf/sleep 등)에서는 약 15fps(66ms)로 물리 틱을 줄임.
- **접근성 화면 탐색 부담 감소 (full)**: 탐색 간격 600ms → 800ms, 타이핑(`TYPE_VIEW_TEXT_CHANGED`) 이벤트는 입력 시각 기록만 하고 전체 트리 탐색을 유발하지 않음, 오버레이가 일시정지되었거나 화면이 꺼져 있으면 탐색하지 않음, 2분마다 런처 앱 목록을 새로 읽을 때 **모든 앱 아이콘(Drawable)을 메인 스레드에서 디코딩하던 것**을 라벨만 읽도록 변경, 부모 노드 조회 후 정리.
- **사용 기록 조회 최적화**: 현재 앱을 아직 못 찾은 경우 1초마다 6시간치 이벤트를 다시 읽던 것을 첫 조회 이후 증분 조회로 변경, 사용 정보 권한 확인 결과를 5초간 캐시.
- **스프라이트 메모리**: 같은 파일을 쓰는 별칭 애니메이션(sleep, dragged, angry, jump, peek, bite)이 스트립을 중복 디코딩하던 것을 한 번만 디코딩해 공유. `onDraw`에서 프레임마다 만들던 `Rect`/`RectF` 제거.
- **버전 상향**: `versionCode = 10`, `versionName = "1.5.1"`.

### 왜 이렇게 설계했는가? (Why)
- 오버레이 창의 크기 변경은 위치 이동보다 훨씬 비쌉니다(재배치 + 서피스 재할당). 창을 동작별로 맞추는 대신 최대 크기로 고정하면 크기 변경이 사라지고, 창 크기에 의존하던 물리 충돌 범위도 일정해집니다.
- 접근성 노드 탐색은 다른 앱 프로세스로 가는 동기 Binder 호출이라, 탐색 대상 앱의 UI까지 느리게 만들 수 있습니다. 탐색 횟수와 탐색 외 작업(아이콘 디코딩)을 줄이는 것이 체감 랙에 가장 크게 작용합니다.

---

## v1.5.0 — 루나·코코 2D 픽셀 스프라이트, 바닥 모드 앱 점프, Z 플립 커버 화면 & 13종 크기 통일
### 변경 내용
- **턱시도냥 루나(`cat_luna`) & 삼색냥 코코(`cat_coco`) 13종 2D 픽셀 스프라이트 전면 교체**: 모모와 동일한 13종 애니메이션(10프레임 자연스러운 걷기 포함)을 각 고양이 무늬·색감으로 교체.
- **앱·화면 인식 안정화**: 사용 정보 접근 권한이 없어도 접근성 활성 창 패키지로 자동 폴백, UsageStats 조회 범위를 6시간(+24시간 폴백)으로 확장, 접근성 서비스가 자체 오버레이 창을 건너뛰고 하위 앱을 읽도록 개선, 설정 화면에 실시간 인식 상태 카드 추가.
- **바닥(평평하게 둠) 모드 추가**: 중력 센서 Z축(`|gz|`)과 수평 기울기(`hypot(gx, gy)`) 히스테리시스로 평평한 상태를 판별. 바닥에 두었을 때 미세 노이즈로 빙글빙글 돌지 않도록 각도를 `0°`로 바로 세우고, 화면 속 앱 아이콘/플랫폼 사이를 걸어가고 포물선 점프로 통통 뛰어다니는 **Flat-Table App-Hopping** 모드로 전환. 폰을 다시 들어 기울이면 4면 착지 반사 물리로 자연스럽게 복귀.
- **Galaxy Z Flip 접었을 때(외부 커버 화면) 동작 보강**: `DisplayManager.DisplayListener`와 `ACTION_SCREEN_OFF` 지연 재검사(350ms/850ms)로 One UI 커버 화면 전환 시 루프가 멈추지 않도록 수정. 활성 보조 디스플레이로 `OverlayManager`의 `WindowManager`를 동적 재바인딩(및 `DEFAULT_DISPLAY` 리사이즈 대응), 커버 화면 해상도에 맞춘 비례 크기 축소 및 좌표 클램핑 적용.
- **13종 전체 애니메이션 표시 크기 통일**: 각 스프라이트의 실제 고양이 머리·몸 픽셀 크기를 측정해 `animations.json`에 동작별 `renderScale` 반영, `PetOverlayView`가 단일 물리 픽셀 스케일로 렌더링하고 `OverlayManager`가 동작에 맞춰 창 크기를 하단 중앙 기준으로 동적 조절하여 `hang_climb`·`hang_fall`·`drag_squirm`이 `walk`·`idle`보다 작아지지 않도록 통일.
- **버전 상향**: `versionCode = 9`, `versionName = "1.5.0"` (`targetSdk = 36`, `play` / `full` 플레이버 모두 빌드 및 서명 검증 완료).

### 왜 이렇게 설계했는가? (Why)
- 기존 물리 엔진은 `gx/gy`만 비교해 폰이 바닥에 평평할 때 미세 노이즈로 4면 전환이 반복되었습니다. Z축 히스테리시스를 도입해 평평한 상태에서는 자연스러운 앱 간 산책·점프로 전환하도록 했습니다.
- 기존 고정 96dp 정사각 창은 세로로 긴 `hang_climb(242px)`·`drag_squirm(306px)`을 절반 이하로 축소시켰습니다. 단일 물리 스케일 + 동작별 동적 창 크기 조절로 모든 포즈에서 같은 고양이 크기를 유지합니다.

---

## v1.4.0 — 2D 픽셀 치즈냥이 스프라이트 전면 교체 & 채팅 중 배보이기 방해
### 변경 내용
- **치즈냥 모모(cat_momo) 13종 2D 픽셀 스프라이트 전면 교체**: idle, 10프레임 자연스러운 보행 walk(발을 들고 딛는 걸음, frames: 10, fps: 12), run, loaf, lie_down, yawn, grab_throw, hang_climb, hang_fall, paw_slap, 앱 날리기 scratch, 배보이기 show_belly, 목덜미 들림 drag_squirm.
  - 기존 상태명(sleep, dragged, angry, jump, peek, bite)은 animations.json의 aliasOf로 새 스프라이트에 연결하고, 더 이상 쓰지 않는 예전 PNG는 삭제.
  - AnimationPlayer가 스트립 너비를 프레임 수로 나눠 자르도록 바꿔, 애니메이션마다 프레임 크기가 달라도 동작. PetOverlayView는 프레임 비율을 유지한 채 창 안에 맞춰 그리고(비율 보존 렌더링), pixelArt일 때 최근접 보간으로 픽셀을 또렷하게 유지.
- **채팅 중 show_belly(배보이기) 방해 장난 추가**: 키보드(IME)가 새로 올라오거나 입력 신호가 감지되면 고양이가 배를 보이며 잠시 방해하고, 끝나면 걸어가거나 대기 상태로 돌아감. 입력한 글자는 읽거나 저장하지 않음.
  - play / full 양쪽 지원: 1px 터치 불가 오버레이로 IME 표시 여부를 감지(KeyboardVisibilityDetector). full 플레이버는 접근성 TYPE_VIEW_TEXT_CHANGED 이벤트로 입력 시각만 기록(TypingPulse)해 보조 신호로 사용.
  - 장난 감도별 쿨다운·확률: 순함 90초/32%, 보통 65초/48%, 심함 45초/68%.
  - 설정 화면에 **채팅 중 배보이기 방해** 토글(기본 ON)과 **배보이기 방해 미리보기** 버튼 추가.
- **Play Store 출시 대응**: applicationId = "com.namdanchu.ihavecat", compileSdk/targetSdk = 36, minSdk = 26 유지, versionCode = 8, versionName = "1.4.0". play 플레이버에는 접근성 서비스가 계속 포함되지 않음.

### 왜 이렇게 설계했는가? (Why)
- 다리가 단순히 좌우로 흔들리던 기존 걷기를, 발을 들고 딛는 10프레임 사이클로 바꿔 걸음이 자연스럽게 보이도록 했습니다.
- 새 스프라이트는 동작마다 캔버스 크기가 달라 고정 128x128 분할로는 잘리거나 늘어날 수 있어, 스트립 기준으로 자르고 비율을 유지해 그리도록 했습니다.
- Play 버전은 접근성 서비스를 쓸 수 없으므로, 키보드 표시 여부만으로도 동작하는 IME 감지 방식을 기본으로 두었습니다.

---

## v1.3.2 — Google Play 타겟 API 36 대응
### 변경 내용
- Google Play Console 요구사항(타겟 API 수준 36 이상)에 맞춰 `compileSdk = 36`, `targetSdk = 36`으로 상향 (`versionCode = 7`, `versionName = "1.3.2"`).
- `applicationId`는 Play Console에 등록된 `com.namdanchu.ihavecat`를 유지.
- AGP 8.7.2는 compileSdk 35까지만 테스트되어 "newer Android Gradle plugin" 경고가 발생하므로, compileSdk 36을 공식 지원하는 **Android Gradle Plugin 8.10.1**로 올리고 Gradle 8.11.1로 빌드. `android.suppressUnsupportedCompileSdk`로 경고를 숨기지 않음.
- Android SDK `platforms;android-36`, `build-tools;36.0.0` 설치 후 서명된 Play Release `.aab` 재빌드.
- `play` 플레이버는 접근성 서비스와 `QUERY_ALL_PACKAGES`를 계속 포함하지 않음. `minSdk`는 26 유지.

### 왜 이렇게 설계했는가? (Why)
- Play는 신규 앱·업데이트가 최신 타겟 API를 쓰도록 요구합니다. 타겟만 올리고 컴파일 SDK를 그대로 두면 최신 API로 빌드되지 않으므로 둘 다 36으로 맞췄습니다.
- 경고 억제보다 AGP를 올리는 편이, 이후 Play 요구사항이 다시 올라가도 빌드 도구가 해당 API를 정식으로 지원한다는 근거가 됩니다.

---

## v1.3.1 — Google Play 패키지명 `com.namdanchu.ihavecat` 적용
### 변경 내용
- `applicationId`를 Play Console에 등록된 **`com.namdanchu.ihavecat`**로 변경 (`versionCode = 6`, `versionName = "1.3.1"`).
- 코드 `namespace`는 `com.pocketmischief.app`로 유지해 `R`/`BuildConfig` 참조를 깨지 않도록 함 (Android Gradle 표준 방식).
- 자기 자신 패키지 판별은 이미 `packageName` / `context.packageName`을 사용하므로 새 applicationId에서도 홈 앱 목록 제외·자기 화면 판별이 그대로 동작.
- 서명된 Play Release `.aab` 재빌드 및 `jarsigner -verify` 통과.

---


## v1.3.0 — Google Play 배포용 `play` / `full` 플레이버 분리 & 서명된 Release `.aab`
### 변경 내용
1. **Gradle Product Flavors 분리 (`play` vs `full`)**
   - `play` 플레이버 (`BuildConfig.ENABLE_ACCESSIBILITY = false`): Google Play 프로덕션 심사 통과를 위해 `AccessibilityService`(`PetAccessibilityService`, `BIND_ACCESSIBILITY_SERVICE`, `accessibility_service_config.xml`)를 **코드·리소스·매니페스트에서 완전히 제거**하고 no-op `ScreenInspectorBridge`를 주입.
   - `play`에서도 나머지 핵심 기능 전부 유지: 3종 고양이, 모든 화면 항상 표시 / 선택 앱 필터(`UsageStatsManager`), Z Flip 보조 디스플레이 바깥화면, 2D 중력·기울기·흔들기 물리 엔진, 4면 고양이 착지 반사, 상태바 상단 벽타기, 물어뜯기 등장 효과, 가상 아이콘 던지기, 말풍선 훔쳐보기, 최근 앱 스와이프 완전 종료(`stopWithTask` + `onTaskRemoved`), 랙 최적화.
   - `full` 플레이버 (`BuildConfig.ENABLE_ACCESSIBILITY = true`): `src/full/`에 `PetAccessibilityService`와 전용 매니페스트를 유지해 사이드로드/개인 테스트 시 실제 앱 아이콘 클릭 차단·앱 발판 착지 기능 그대로 사용 가능.
2. **Release 서명 & R8 최적화 빌드 (`bundlePlayRelease`)**
   - `isMinifyEnabled = true`, `isShrinkResources = true` + `proguard-rules.pro` 적용.
   - 로컬 `signing/keystore.properties`(git 제외)를 통한 Release 서명 자동 구성 및 `jarsigner -verify` 검증 완료.

### 왜 이렇게 설계했는가? (Why)
- Google Play 스토어는 장애인 보조 목적이 아닌 앱의 `AccessibilityService` 선언을 프로덕션 심사에서 엄격히 반려합니다.
- `src/play`와 `src/full`로 `ScreenInspectorBridge`를 깔끔하게 분리해 두면, Play 스토어에는 정책 100% 준수 `.aab`를 올리면서도 개인 기기·유튜브 시연용 `full` 빌드도 같은 저장소에서 동시에 유지할 수 있습니다.

---


## v1.2.1 — 4면 고양이 착지 반사(Cat Righting Reflex), 랙 전면 최적화, 제한된 설정 바로가기
### 변경 내용
1. **랙(버벅임) 전면 최적화**
   - **Binder IPC 제거**: `OverlayManager.getSafeBounds()` 결과를 캐싱(`cachedSafeBounds`, 화면 변경 시에만 갱신)하고, `PetOverlayService.onSensorChanged()`에서 매 이벤트마다 `DisplayManager.getDisplay().rotation`을 호출하던 IPC를 `cachedDisplayRotation` 캐시로 교체.
   - **`updateViewLayout()` 최소화**: 30fps(`33ms`) 물리 루프에서 실제 좌표가 변경(`result.moved`)되었을 때만 `WindowManager.updateViewLayout()`을 호출하고, 착지 후 정지 상태일 때는 fast-path로 즉시 스킵.
   - **센서 부하 절감**: `SENSOR_DELAY_GAME` → `SENSOR_DELAY_UI`로 낮추고, `onSensorChanged()` 내부를 zero-allocation / 제곱거리 비교(`magSq > SHAKE_THRESHOLD_SQ`)로 경량화.
   - **접근성 트리 탐색 디바운스**: `PetAccessibilityService`에서 자기 앱(`com.pocketmischief.app`) 이벤트를 완전 무시하고, `Handler` 기반 **600ms 디바운스** + 탐색 상한(**깊이 10, 노드 120개**)을 적용.
   - **스마트 `invalidate()`**: 프레임이 넘어가거나 회전 각도가 `1°` 이상 변했을 때만 뷰를 다시 그림.
2. **4면 고양이 착지 반사 (`LandingSurface`: `BOTTOM / LEFT / RIGHT / TOP`)**
   - 폰을 좌·우·거꾸로 어느 방향으로 돌려도 중력 벡터 `(gx, gy)`의 주 방향을 즉시 판별해 목표 각도(`0° / 90° / -90° / 180°`)로 **공중에서 빠르게 회전(틱당 28°, 90° 회전에 약 105ms)**시켜, 벽에 부딪히기 전에 항상 발부터 착지하도록 구현.
   - 4개 벽면 모두에 착지(`isGrounded = true`) 및 해당 벽면을 따라 걷기(`BOTTOM/TOP`은 가로, `LEFT/RIGHT`는 세로) 지원, 벽 충돌 시 떨림/과도한 바운스 제거.
3. **Android 13+ 제한된 설정 허용 바로가기**
   - 접근성 권한 카드 아래에 **"앱 정보 열기"** 버튼(`ACTION_APPLICATION_DETAILS_SETTINGS`)과 안내 문구 추가.

### 왜 이렇게 설계했는가? (Why)
- Android 오버레이에서 `WindowManager.currentWindowMetrics`나 `Display.rotation`을 매 프레임/센서 이벤트마다 부르면 시스템 서버(`WindowManagerService`)와 초당 수십~수백 번 Binder IPC가 발생해 기기 전체 UI가 버벅입니다. 이를 이벤트 기반 캐시로 바꾸고 정지 시 `updateViewLayout()`을 완전히 건너뛰면 체감 랙이 극적으로 사라집니다.
- 고양이가 옆면이나 머리로 벽에 부딪히면 부자연스럽기 때문에, 실제 고양이의 "공중 회전 착지 반사(Cat Righting Reflex)"처럼 중력 방향이 바뀐 순간 최단 각도로 빠르게 회전해 4면 어디든 발부터 안착하도록 설계했습니다.

---


## v1.2.0 — 2D 중력·기울기·흔들기 물리 엔진 & 앱 아이콘/UI 발판 올라타기
### 변경 내용
1. **멀티 플랫폼 발판 인식 (`PetAccessibilityService.getDetectedPlatforms()`)**
   - 홈 화면의 정리된 앱 아이콘·폴더·위젯과 앱 내부의 카드·툴바·헤더 상단을 `PlatformLedge(left, right, topY, label)`로 수집.
   - 같은 가로 줄(`±12dp`)에 놓인 인접 아이콘(`간격 <= 24dp`)을 하나의 연속 선반으로 자동 병합(`mergeRowPlatforms`)해 고양이가 정리된 앱 줄 위를 매끄럽게 걸어다닐 수 있도록 구현.
2. **실시간 2D 중력 · 좌우 기울기 · 흔들기 물리 엔진 (`physics/PetPhysicsEngine.kt`)**
   - `SensorManager`(`TYPE_GRAVITY` + `TYPE_LINEAR_ACCELERATION`, 미지원 기기용 `TYPE_ACCELEROMETER` LPF/HPF 폴백)를 화면 회전(`Surface.ROTATION_0/90/180/270`)에 맞춰 2D 화면 중력 벡터 `(gx, gy)`로 변환.
   - **원웨이 플랫폼 충돌**: 낙하 중(`vy >= 0`) 고양이 발이 앱 아이콘/위젯/카드 상단에 닿으면 착지(빠르게 떨어지면 귀여운 소폭 바운스), 기울이거나 끝까지 걸어가면 발판에서 아래로 자연스럽게 낙하!
   - **드래그 후 공중 놓기**: 손가락으로 고양이를 들어 공중에서 놓으면 중력을 받아 아래 있는 앱 아이콘이나 화면 바닥으로 떨어짐.
   - **흔들기(Shake) 반응**: 선형 가속도 크기가 `13.5 m/s²`를 넘으면(쿨다운 600ms) 위·옆으로 튕겨 오르며 발판에서 떨어지고 놀란 애니메이션(`dragged/angry`) 재생.
   - **벽타기와 중력의 조화**: `CLIMB_WALL` 동안만 중력을 잠시 멈춰 벽을 타고 올라간 뒤, 상단 발판에 도착하면 다시 중력을 켜 자연스럽게 올라타도록 연동.
   - **배터리 절전 센서 수명주기**: 오버레이가 표시 중이고 화면이 켜져 있을 때만 센서를 등록(`SENSOR_DELAY_GAME`), `ACTION_SCREEN_OFF`·일시정지·종료 시 즉시 `unregisterListener`.
3. **설정 UI 추가**
   - **중력 · 기울기 · 흔들기 물리 엔진** 스위치 (`gravityPhysicsEnabled`, 기본 ON)
   - **정리된 앱 아이콘/UI 위 올라타기 (발판 인식)** 스위치 (`appPlatformLandingEnabled`, 기본 ON)

### 왜 이렇게 설계했는가? (Why)
- **같은 줄 앱 아이콘 병합**: 홈 화면 아이콘 사이에 10~20dp 빈틈이 있으면 고양이가 걷다가 아이콘 틈으로 계속 빠집니다. 같은 행(`±12dp`)의 인접 아이콘을 하나의 연속 선반으로 합쳐주면 "정리된 앱 줄 위를 걷는" 자연스러운 플랫포머 경험이 나옵니다.
- **기울기 데드존(`1.45 m/s²`)**: 손으로 폰을 평범하게 들고 있을 때의 미세한 손떨림으로 고양이가 자꾸 구석으로 밀리지 않도록 데드존을 두고, 의도적으로 좌우로 기울일 때만 시원하게 미끄러지도록 튜닝했습니다.
- **센서 즉시 해제**: 가속도·중력 센서를 화면 꺼짐 시 해제하지 않으면 백그라운드 배터리를 크게 소모하므로, `syncSensors()`를 루프 상태와 1:1로 묶어 누수를 원천 차단했습니다.

---


## v1.1.0 — Galaxy Z Flip 실기기 피드백 5종 반영
### 변경 내용
1. **모든 화면에서 항상 표시 & UsageStats 가시성 버그 수정**
   - `alwaysShowMode`("모든 화면에서 항상 표시")를 `PACKAGE_USAGE_STATS` 권한 여부와 완전히 분리: ON일 때는 권한 유무·선택 앱 수와 무관하게 홈 화면, Pocket Mischief 자체 화면, 모든 앱에서 즉시 표시.
   - `AppUsageDetector` 초기(cold-start) 조회 범위를 5분(`300_000ms`)으로 확장하고, `queryEvents()`에 최근 이벤트가 없을 경우 `queryUsageStats(INTERVAL_DAILY)`의 `lastTimeUsed` 최신 앱으로 폴백하도록 개선.
2. **Galaxy Z Flip 바깥화면(Flex Window / 세컨더리 디스플레이) 지원**
   - `OverlayManager.syncSecondaryCoverDisplay()` 추가: `DisplayManager.displays`에서 `displayId != DEFAULT_DISPLAY`인 활성 세컨더리 디스플레이를 감지해 `createWindowContext(display, TYPE_APPLICATION_OVERLAY, null)`로 `64dp x 64dp` 커버 전용 오버레이를 부착.
   - Z Flip을 닫아 내부 메인 화면이 꺼져도(`ACTION_SCREEN_OFF`) 커버 디스플레이 오버레이가 활성화되어 있으면 프레임 루프를 유지해 바깥화면에서 고양이가 계속 움직이도록 개선.
   - 특정 Samsung One UI 버전에서 서드파티 세컨더리 디스플레이 오버레이를 OS 차원에서 차단하는 경우에도 메인 오버레이가 죽지 않도록 `runCatching` 안전 처리 및 로그 기록.
3. **실제 앱 아이콘 인식·던지기 + 6초 임시 클릭 차단 (`PetAccessibilityService` + `IconBlockerOverlayView`)**
   - 선택 권한인 `PetAccessibilityService` 추가: 화면에 보이는 실제 런처 앱 아이콘(`DetectedAppIcon`)의 위치(`Rect`)와 패키지를 인식.
   - `THROW_ICON` 발동 시 `PackageManager.getApplicationIcon()`으로 **실제 앱 아이콘 비트맵**을 가져와 던지고, 원래 아이콘 좌표에 터치를 가로채는 `IconBlockerOverlayView`(`FLAG_NOT_TOUCHABLE` 미사용)를 6초간 올려 **실제 클릭을 차단**("도망감! 6s" 카운트다운 + 탭 시 흔들림 피드백). 6초 후 `RETURN_ICON` 복귀 애니메이션과 함께 차단 창 자동 제거.
4. **최근 앱 목록 스와이프 종료 시 완전 종료 (YouTube Music 스타일)**
   - `AndroidManifest.xml`에 `android:stopWithTask="true"` 추가.
   - `PetOverlayService.onStartCommand()` 반환값을 `START_NOT_STICKY`로 변경하고 `onTaskRemoved()`에서 모든 오버레이(메인·커버·이펙트·아이콘 차단) 정리 + `stopForeground(STOP_FOREGROUND_REMOVE)` + `stopSelf()` 호출.
5. **실제 앱 상단 바 인식 및 벽타기·올라타기**
   - `PetAccessibilityService`에서 실행 중인 앱의 상단 툴바/헤더 바(`Toolbar`, `ActionBar`, `toolbar/header/app_bar` ID 등) 하단 Y 좌표를 감지(접근성 미허용 시 상태바 하단으로 폴백).
   - `CharacterController`에 `APPROACH_WALL → CLIMB_WALL(90° 회전 수직 등반) → TOP_BAR_WALK → TOP_BAR_LOAF` 상태 머신 추가 및 설정 화면에 **벽 타고 앱 상단 올라타기** 토글 + **벽타기 미리보기** 버튼 추가.

### 왜 이렇게 설계했는가? (Why)
- **Z Fold vs Z Flip 바깥화면의 근본적 차이**: Z Fold의 바깥화면은 `Display 0`의 해상도 전환이지만, Z Flip의 바깥화면(Flex Window)은 OS 수준에서 별도의 **세컨더리 디스플레이(`displayId != 0`)**입니다. 따라서 `createWindowContext(secondaryDisplay, ...)`로 전용 `WindowManager`를 얻어야 합니다.
- **실제 아이콘 클릭 차단의 안전한 구현**: 런처 DB를 수정하지 않고도, 던져진 아이콘의 정확한 `Rect` 위에 6초 동안만 터치를 흡수하는 작은 오버레이(`IconBlockerOverlayView`)를 올렸다가 자동 제거하면 시스템 손상 없이 "진짜로 아이콘이 도망가서 안 눌리는" 장난을 구현할 수 있습니다.
- **`stopWithTask="true"` + `START_NOT_STICKY` + `onTaskRemoved()` 3종 세트**: Android에서 `START_STICKY` 서비스는 최근 앱에서 스와이프해 닫아도 OS가 재시작시켜 버립니다. 3가지를 함께 적용해야 YouTube Music처럼 앱을 닫으면 깔끔하게 종료됩니다.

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
