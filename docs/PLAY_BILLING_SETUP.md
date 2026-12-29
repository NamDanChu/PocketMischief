# Google Play 인앱 결제(츄르 상점) 설정 가이드

Pocket Mischief `v1.6.0`부터 Google Play Billing Library(`billing-ktx:7.1.1`) 기반의 **소모성 츄르 상품 3종**이 포함되어 있습니다.
실제 결제가 동작하려면 Google Play Console에서 아래 절차를 완료해야 합니다.

---

## 1. 사전 요건: 결제 프로필(판매자 계정) 설정
1. [Google Play Console](https://play.google.com/console) → **설정 → 결제 프로필**에서 **판매자 계정(Merchant account)**을 생성하고 세금/정산 계좌 정보를 등록합니다.
2. 판매자 계정이 승인되지 않으면 인앱 상품 생성 및 유료 결제가 활성화되지 않습니다.

---

## 2. Play Console에 인앱 상품 3종 등록
**수익 창출 → 제품 → 인앱 상품 → 상품 만들기**에서 아래 **정확한 제품 ID**로 3개 상품을 생성하고 모두 **활성화**합니다.

| 제품 ID (정확히 일치 필수) | 권장 상품명 | 지급 츄르 | 권장 가격(KRW) | 상품 유형 |
|---|---|---:|---:|---|
| `churu_300` | 츄르 300개 | 300 | ₩1,200 | 일회성 소모성 상품 (In-app) |
| `churu_1000` | 츄르 1,000개 | 1,000 | ₩3,300 | 일회성 소모성 상품 (In-app) |
| `churu_3000` | 츄르 3,000개 | 3,000 | ₩8,800 | 일회성 소모성 상품 (In-app) |

> **참고**: 앱은 가격을 하드코딩하지 않고 `BillingClient.queryProductDetailsAsync()`로 Play Console에 등록된 현지화 가격(`formattedPrice`)을 자동으로 불러와 표시합니다. 상품이 아직 등록되지 않았거나 Play 스토어를 통하지 않은 설치에서는 대체 문구가 표시됩니다.

---

## 3. 테스트 트랙 및 라이선스 테스터 설정
1. **내부 테스트(Internal testing)** 트랙에 `PocketMischief-v1.6.0-play-release.aab`를 업로드하고 출시합니다.
   - 접근성이 포함된 `full` 플레이버(`ENABLE_BILLING = false`)는 직접 설치용이므로 상점이 비활성화되어 있습니다.
2. **설정 → 라이선스 테스트**에 테스트할 Google 계정을 추가하고 라이선스 응답을 `RESPOND_NORMALLY`로 설정합니다.
3. 테스트 기기에서 Play 스토어의 내부 테스트 링크를 통해 앱을 설치해야 테스트 결제 카드(실제 청구 없음)로 구매·소비·복원을 검증할 수 있습니다.

---

## 4. 확률형 아이템 확률 공개 의무 (대한민국 게임산업법 및 Google Play 정책)
- 유료로 구매 가능한 재화(츄르)로 확률형 아이템(펫 스킨 뽑기)을 획득할 수 있으므로, **국내 게임산업법** 및 **Google Play 결제/확률 공개 정책**에 따라 **뽑기 화면에 등급별·개별 스킨 획득 확률표가 상시 노출**되어 있습니다.
  - 일반 70% (스킨 간 균등 · 중복 환급 20츄르)
  - 레어 25% (스킨 간 균등 · 중복 환급 40츄르)
  - 전설 5% (스킨 간 균등 · 중복 환급 100츄르)
- 추후 스킨 종류나 확률을 변경할 경우, 앱 내 확률표와 스토어 설명이 항상 일치하도록 유지해야 합니다.

---

## 5. 향후 권장 사항: 서버 측 영수증 검증(Server-side Verification)
- 현재 `v1.6.0`은 클라이언트에서 `consumeAsync()` 완료 후 `purchaseToken` 중복 지급 방지(`ChuruWallet.creditPurchaseOnce`)를 통해 로컬 지갑에 즉시 지급하며, 앱 재시작 시 `queryPurchasesAsync()`로 미소비 결제를 자동 복원합니다.
- 정식 유료 운영 규모가 커질 경우, 변조 방지 및 환불/취소 동기화를 위해 **Google Play Developer API (`purchases.products.get` / Real-time Developer Notifications)**를 사용하는 백엔드 서버 검증을 추가하는 것을 권장합니다.
