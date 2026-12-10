# 창문 측정 저장 필드

방 저장 JSON은 schema_version 3이며 `corners`, `area_square_meters`, `perimeter_meters`, `windows`를 포함합니다.
Room의 바닥 좌표 y=0과 Window의 높이 좌표를 구분해야 합니다.

| 창문 JSON 키 | 값 |
| --- | --- |
| window_id | 문자열 UUID |
| wall_index | 연결할 벽 인덱스, 0부터 시작. 방 corners[wall_index] → corners[(wall_index+1)%n] |
| status | COMPLETE |
| floor_reference | x/y/z, 선택한 바닥점의 벽면 투영. y=0 |
| sill_height_m | 바닥에서 창문 하단까지 수직 높이 |
| width_m | 창문 가로 폭 |
| height_m | 창문 자체의 세로 높이 |
| top_height_m | 바닥에서 창문 상단까지 수직 높이 |
| area_square_meters | 창문 폭 × 높이 |
| corners | 정렬·보정한 창문 네 모서리. order_index 0~3, 좌하→우하→우상→좌상 |
| measured_corners | 확인 단계에서 얻은 보정 전 네 지점의 방 로컬 좌표. 미터, 3자리 |
| floor_measurement_method | ARCORE_SURFACE_HIT |
| window_measurement_method | MEASURED_WALL_RAY_INTERSECTION |
| max_plane_residual_m | 벽 수직 평면에서 점까지 최대 수평 편차. 센서 정확도 수치가 아님 |
| saved_at | ISO 8601 한국시간 +09:00 |

창문 번호와 벽 번호는 화면에서 1부터 표시하며 JSON wall_index와 order_index는 0부터 저장합니다.
`measured_corners`는 원본 카메라나 깊이 이미지가 아니라 선택 벽 광선 교점의 로컬 좌표입니다.
일사량 계산에서 창문 좌표를 쓰려면 이 앱의 ARCore 수평축을 사용하는 방 좌표계와 맞춰야 합니다.
진북 방향을 자동 측정하여 함께 보내는 기능은 이 첨부본 확장에 포함되지 않습니다.
창문 꼭짓점 순서는 방 안에서 바라본 좌하→우하→우상→좌상입니다. 외부 법선이 필요하면 방 내부 방향을 확인하여 법선 부호를 결정해야 합니다.

예시 값은 바닥 기준 0.800m 높이에서 시작하고 폭 2.000m, 높이 1.200m인 창문입니다:

```json
{
  "window_id": "example-window",
  "wall_index": 0,
  "status": "COMPLETE",
  "floor_reference": {"x": 2.000, "y": 0.000, "z": 0.000},
  "sill_height_m": 0.800,
  "width_m": 2.000,
  "height_m": 1.200,
  "top_height_m": 2.000,
  "area_square_meters": 2.400,
  "corners": [
    {"order_index": 0, "x": 1.000, "y": 0.800, "z": 0.000},
    {"order_index": 1, "x": 3.000, "y": 0.800, "z": 0.000},
    {"order_index": 2, "x": 3.000, "y": 2.000, "z": 0.000},
    {"order_index": 3, "x": 1.000, "y": 2.000, "z": 0.000}
  ],
  "floor_measurement_method": "ARCORE_SURFACE_HIT",
  "window_measurement_method": "MEASURED_WALL_RAY_INTERSECTION",
  "saved_at": "2026-10-05T19:30:00+09:00"
}
```

위 예시는 수치 확인용 발췌입니다. 실제 저장 객체에는 표의 measured_corners와 max_plane_residual_m도 포함됩니다.
