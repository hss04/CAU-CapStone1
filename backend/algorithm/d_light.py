"""d. 직사광(Fdirect) + 1차 산란광(Vwindow_simple) -> PPFD -> DLI (CLAUDE.md 9장 / 알고리즘 문서 4~9장).

창문 1개 + 직사각형 방: compute_light_result() (예전 방식, 그대로 유지)
창문 여러 개 + 다각형 방 + 벽 가림: compute_light_multi() (백엔드 연동용, grid_dli_service.compute_room_dli가 씀)
  - 직사광: 창문 중 하나라도 [그 창문 SKY에서 해 위치가 하늘 + Ray가 창문 통과 + 다른 벽에 안 막힘]이면 1
  - 산란광: 창문별 Vwindow(벽에 막힌 샘플 Ray 제외)를 합산
두 방식 모두 직사광에는 WINDOW_TRANSMITTANCE_DIRECT(기본 0.63), 산란광에는 WINDOW_TRANSMITTANCE_DIFFUSE(기본 0.75)
창문 보정 계수(실측 보정값)를 곱한다.
"""

import math
from dataclasses import dataclass

import pandas as pd

try:  # 패키지/평면 import 둘 다 지원 - __init__.py 참고
    from .a_grid import GridCell
    from .c_sky import lookup_sky
    from .models import Room, Window
    from .room_geometry import Wall, blocked_by_other_walls
except ImportError:
    from a_grid import GridCell
    from c_sky import lookup_sky
    from models import Room, Window
    from room_geometry import Wall, blocked_by_other_walls

K_PPFD = 2.04  # μmol/J. 순수 변환계수 4.73 x 태양광 중 PAR 비율 약 43~45%
DT_SEC = 600  # 10분 간격

# 창문 보정 계수(실효 투과율): 창밖 일사량 중 창문을 지나 실내 바닥에 닿는 비율. 직사광·산란광을 따로 둔다.
# 1차 설계에서는 범위 제외(1.0)였고, PAR 광량계 실측으로 정함:
#   - 11/26~12/01: 하나의 값 τ=0.4를 직사·산란 모두에 적용(유리 안/밖 비교 11/28·12/01 -> 0.35~0.50 / 0.37~0.43).
#     그런데 산란광만 있는 시간은 τ=0.4로 실측보다 46~48% 낮게 나옴: 실측 ÷ 보정 전 예측 = 0.76(11/26), 0.74(12/01)
#   - 12/03(맑음): 서버 방 데이터(오늘 새 스캔, 방향을 지도로 확인)로 식물 3곳을 실측
#       해 드는 두 곳: 실측 약 400, τ=0.4 예측 249·251 -> 직사광에 필요한 계수 약 0.63
#       해 안 드는 곳: 실측 약 40, τ=0.4 예측 22 -> 산란광에 필요한 계수 약 0.71 (앞의 0.74·0.76과 일치)
#   - 직사 0.63 > 0.4인 이유: 0.4를 맞춘 평소 자리(창문 중심 50cm)는 한낮에 십자 창틀 세로대 그림자가 지는 자리였음.
#     그림자 없는 자리 기준이 0.63. 맑은 날 예보 직사 일사량이 실제보다 약하게 잡히는 경향(맑은 하늘 대비 약 0.7)도
#     이 계수에 함께 들어가 있음 -> 흐린 날은 과대 예측될 수 있음
# 집·창문마다 다르므로 compute_room_dli payload의 "window_transmittance"(둘 다), "window_transmittance_direct",
# "window_transmittance_diffuse"(각각)로 바꿀 수 있다.
WINDOW_TRANSMITTANCE_DIRECT = 0.63
WINDOW_TRANSMITTANCE_DIFFUSE = 0.75

Vec3 = tuple[float, float, float]


def _sub(a: Vec3, b: Vec3) -> Vec3:
    return (a[0] - b[0], a[1] - b[1], a[2] - b[2])


def _dot(a: Vec3, b: Vec3) -> float:
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


def _cross(a: Vec3, b: Vec3) -> Vec3:
    return (
        a[1] * b[2] - a[2] * b[1],
        a[2] * b[0] - a[0] * b[2],
        a[0] * b[1] - a[1] * b[0],
    )


def sun_direction(azimuth_deg: float, elevation_deg: float, x_axis_azimuth_deg: float) -> Vec3:
    """방위각·고도각(진북 기준) -> 방 좌표계 단위 방향 벡터 (격자 -> 태양 방향).

    진북 기준 방위각을 방의 X축 방위각(x_axis_azimuth_deg)만큼 빼서 "방 좌표계에서 X축으로부터
    잰 각도(rel)"로 바꾼 다음 구면좌표 공식을 적용. CLAUDE.md 3장 좌표계(X=가로, Y=높이, Z=안쪽) 기준이라
    Y성분이 sin(고도각)이 되고, X/Z성분은 수평면상 cos(고도각)을 rel로 다시 나눈 값.
    """
    rel = math.radians(azimuth_deg - x_axis_azimuth_deg)
    el = math.radians(elevation_deg)
    return (math.cos(rel) * math.cos(el), math.sin(el), math.sin(rel) * math.cos(el))


def ray_window_hit(p: Vec3, d: Vec3, window: Window) -> Vec3 | None:
    """R(u) = P + u*d 가 창문 사각형 내부를 통과하면 그 통과점 q, 아니면 None. u = ((C-P)*n) / (d*n).

    1) Ray와 창문이 놓인 평면의 교점(u)을 구함 (평면의 법선 n과 내적으로 거리 비율 계산)
    2) denom(d·n)이 0에 가까우면 Ray가 평면과 거의 평행 -> 교점 없음
    3) u<=0이면 교점이 격자 셀 뒤쪽(태양 반대 방향)에 있다는 뜻이라 통과 아님
    4) 교점 q를 창문의 가로(edge_u)/세로(edge_v) 축에 투영한 s, t가 둘 다 [0,1]이면
       사각형(창문) 내부를 실제로 지나간 것
    통과점 q는 벽 가림 검사(칸 -> q 선분이 다른 벽을 지나는지)에 쓴다.
    """
    edge_u = _sub(window.v1, window.v0)  # 가로
    edge_v = _sub(window.v3, window.v0)  # 세로
    n = _cross(edge_v, edge_u)  # 바깥 방향 법선 = (V3-V0) x (V1-V0)

    denom = _dot(d, n)
    if abs(denom) < 1e-9:
        return None

    u = _dot(_sub(window.v0, p), n) / denom
    if u <= 0:
        return None

    q = (p[0] + u * d[0], p[1] + u * d[1], p[2] + u * d[2])
    qv = _sub(q, window.v0)
    s = _dot(qv, edge_u) / _dot(edge_u, edge_u)
    t = _dot(qv, edge_v) / _dot(edge_v, edge_v)
    if 0.0 <= s <= 1.0 and 0.0 <= t <= 1.0:
        return q
    return None


def ray_window_intersect(p: Vec3, d: Vec3, window: Window) -> bool:
    """R(u) = P + u*d 가 창문 사각형 내부를 통과하면 True (판정 공식은 ray_window_hit 참고)."""
    return ray_window_hit(p, d, window) is not None


def vwindow_simple(
    cell: GridCell, window: Window, x_axis_azimuth_deg: float, az_step: int = 10, el_step: int = 10
) -> float:
    """1차 산란광 공간 계수: 상반구 샘플 Ray 중 창문을 통과한 비율 (고도 가중치 미적용).

    하늘 전체(산란광은 하늘 모든 방향에서 고르게 온다고 가정, 균일 확산 모델)를 az_step x el_step
    격자로 나눠서 각 칸의 중앙 방향으로 Ray를 쏴보고, 그중 몇 개가 창문을 통과하는지 비율로 계산.
    "이 셀에서 하늘을 올려다봤을 때 창문이 차지하는 비중"에 대한 근사치라고 보면 됨.
    """
    p = (cell.x, cell.y, cell.z)
    total = 0
    passed = 0
    for az in range(0, 360, az_step):
        for el in range(0, 90, el_step):
            d = sun_direction(az + az_step / 2, el + el_step / 2, x_axis_azimuth_deg)  # 각 칸의 중앙 방향
            total += 1
            if ray_window_intersect(p, d, window):
                passed += 1
    return passed / total if total else 0.0


def build_vwindow_cache(
    grid: list[list[GridCell]], window: Window, x_axis_azimuth_deg: float
) -> list[list[float]]:
    """방 구조/창문이 바뀌지 않는 한 1회 계산해서 재사용하는 격자별 Vwindow_simple."""
    return [
        [vwindow_simple(cell, window, x_axis_azimuth_deg) for cell in row]
        for row in grid
    ]


def compute_light_result(
    room_id: int,
    date: str,
    room: Room,
    window: Window,
    grid: list[list[GridCell]],
    solar_df: pd.DataFrame,
    resolved_sky: list[list[int]],
    vwindow_cache: list[list[float]],
    rows: int,
    cols: int,
    transmittance_direct: float = WINDOW_TRANSMITTANCE_DIRECT,
    transmittance_diffuse: float = WINDOW_TRANSMITTANCE_DIFFUSE,
) -> dict:
    direct_dli = [[0.0] * cols for _ in range(rows)]
    diffuse_dli = [[0.0] * cols for _ in range(rows)]

    for row in range(rows):
        for col in range(cols):
            cell = grid[row][col]
            p = (cell.x, cell.y, cell.z)
            vwin = vwindow_cache[row][col]
            acc_direct = 0.0
            acc_diffuse = 0.0

            for _, t in solar_df.iterrows():
                az, el = t["azimuth_deg"], t["elevation_deg"]
                dni, dhi = t["dni"], t["dhi"]

                # 이 시각에 태양이 있는 방향이 SKY(뚫려있음)인지 먼저 확인 -> NON-SKY면(건물 등에 가림)
                # 창문 Ray 검사할 필요도 없이 바로 직사광 0
                s_sky = lookup_sky(resolved_sky, az, el)
                if s_sky == 1:
                    d = sun_direction(az, el, room.x_axis_azimuth_deg)
                    fdirect = 1 if ray_window_intersect(p, d, window) else 0
                else:
                    fdirect = 0

                # DNI는 "태양 광선에 수직인 면" 기준 세기라서, 격자 셀이 놓인 수평면(y=0) 기준으로
                # 바꾸려면 sin(고도각)을 곱해야 함 (고도각이 낮을수록, 즉 해가 비스듬할수록 수평면에
                # 닿는 실질 에너지가 줄어듦 - 람베르트 코사인 법칙). 창문을 지나며 직사광 보정 계수만큼 남음
                i_direct = dni * math.sin(math.radians(el)) * fdirect * transmittance_direct
                # 산란광은 방향성이 없다고 가정 -> DHI에 "하늘 중 창문이 차지하는 비중(vwin)"과 산란광 보정 계수를 곱함
                i_diffuse = dhi * vwin * transmittance_diffuse

                # W/m^2(=J/s/m^2) -> PPFD(μmol/s/m^2)로 K_PPFD를 곱하고, DT_SEC(600초)를 곱해서
                # 이 10분 구간 동안 쌓인 광량(μmol/m^2)을 누적
                acc_direct += i_direct * K_PPFD * DT_SEC
                acc_diffuse += i_diffuse * K_PPFD * DT_SEC

            # μmol/m^2 -> mol/m^2(DLI 단위)로 바꾸려고 1,000,000으로 나눔
            direct_dli[row][col] = round(acc_direct / 1_000_000, 2)
            diffuse_dli[row][col] = round(acc_diffuse / 1_000_000, 2)

    total_dli = [
        [round(direct_dli[r][c] + diffuse_dli[r][c], 2) for c in range(cols)]
        for r in range(rows)
    ]

    return {
        "room_id": room_id,
        "date": date,
        "grid": {
            "rows": rows,
            "cols": cols,
            "cell_w_m": round(room.width_m / cols, 3),
            "cell_d_m": round(room.depth_m / rows, 3),
        },
        "unit": "mol/m2/day",
        "direct_dli": direct_dli,
        "diffuse_dli": diffuse_dli,
        "total_dli": total_dli,
    }


# ---------------------------------------------------------------------------
# 창문 여러 개 + 다각형 방 + 벽 가림 (백엔드 연동용)
# ---------------------------------------------------------------------------


@dataclass
class WindowSource:
    """계산에 쓰는 창문 하나: 꼭짓점 + 붙어 있는 벽 번호 + 그 창문에서 찍은 SKY 지도(-1 처리 끝난 것)."""

    window: Window
    wall_index: int | None
    resolved_sky: list[list[int]]


def _passes_window(p: Vec3, d: Vec3, source: WindowSource, walls: list[Wall]) -> bool:
    """칸 p에서 방향 d로 쏜 Ray가 이 창문을 통과하고, 그 사이를 다른 벽이 막지 않으면 True."""
    q = ray_window_hit(p, d, source.window)
    if q is None:
        return False
    return not blocked_by_other_walls((p[0], p[2]), (q[0], q[2]), walls, source.wall_index)


def vwindow_with_walls(
    cell: GridCell,
    source: WindowSource,
    x_axis_azimuth_deg: float,
    walls: list[Wall],
    az_step: int = 10,
    el_step: int = 10,
) -> float:
    """vwindow_simple과 같은 샘플링(상반구 az_step x el_step)에 벽 가림만 추가한 창문 하나의 산란광 계수."""
    p = (cell.x, cell.y, cell.z)
    total = 0
    passed = 0
    for az in range(0, 360, az_step):
        for el in range(0, 90, el_step):
            d = sun_direction(az + az_step / 2, el + el_step / 2, x_axis_azimuth_deg)
            total += 1
            if _passes_window(p, d, source, walls):
                passed += 1
    return passed / total if total else 0.0


def compute_light_multi(
    cells: list[list[GridCell | None]],
    x_axis_azimuth_deg: float,
    sources: list[WindowSource],
    walls: list[Wall],
    solar_df: pd.DataFrame,
    transmittance_direct: float = WINDOW_TRANSMITTANCE_DIRECT,
    transmittance_diffuse: float = WINDOW_TRANSMITTANCE_DIFFUSE,
) -> tuple[list[list[float | None]], list[list[float | None]]]:
    """격자별 (direct_dli, diffuse_dli). cells[r][c]가 None(방 밖)인 칸은 결과도 None.

    직사광: 시점마다, 창문 중 하나라도 [SKY + 통과 + 벽에 안 막힘]이면 fdirect=1
            (창문 두 개를 동시에 통과하는 광선은 없으므로 "하나라도"로 충분, 중복 합산 방지)
    산란광: 창문별 Vwindow 합 x DHI. Vwindow는 시간과 무관하므로 칸마다 1번만 계산하고,
            DHI 쪽은 하루 합계(Σ DHI x K_PPFD x DT_SEC)를 미리 구해 곱한다.
    직사광에는 transmittance_direct, 산란광에는 transmittance_diffuse(창문 보정 계수)를 곱한다.
    """
    direct_dli, diffuse_dli, _ = _light_core(
        cells, x_axis_azimuth_deg, sources, walls, solar_df, None, transmittance_direct, transmittance_diffuse
    )
    return direct_dli, diffuse_dli


def compute_light_multi_with_series(
    cells: list[list[GridCell | None]],
    x_axis_azimuth_deg: float,
    sources: list[WindowSource],
    walls: list[Wall],
    solar_df: pd.DataFrame,
    series_cells: str | set[tuple[int, int]] = "all",
    transmittance_direct: float = WINDOW_TRANSMITTANCE_DIRECT,
    transmittance_diffuse: float = WINDOW_TRANSMITTANCE_DIFFUSE,
) -> tuple[list[list[float | None]], list[list[float | None]], dict]:
    """compute_light_multi + 시점별(10분) PPFD.

    series_cells: "all"이면 방 안 전체 칸, {(row, col), ...}이면 그 칸만 시점별 값을 만든다.
                  DLI(하루 합계)는 항상 방 안 전체 칸을 계산한다.
    세 번째 반환값: {"direct_ppfd": [t][row][col], "diffuse_ppfd": [t][row][col]}  (μmol/m^2/s, 소수 1자리)
                    t는 solar_df의 행 순서(해 떠 있는 10분 구간). 방 밖 칸, 지정 안 한 칸은 None.
                    direct_ppfd = τd x DNI x sin(고도) x K_PPFD x fdirect,  diffuse_ppfd = τs x DHI x K_PPFD x Vwindow
                    (τd = transmittance_direct, τs = transmittance_diffuse, 창문 보정 계수)
                    Σ(ppfd x DT_SEC) / 1e6 = 그 칸의 DLI (반올림 오차 범위)
    """
    return _light_core(cells, x_axis_azimuth_deg, sources, walls, solar_df, series_cells,
                       transmittance_direct, transmittance_diffuse)


def _light_core(cells, x_axis_azimuth_deg, sources, walls, solar_df, series_cells,
                transmittance_direct=WINDOW_TRANSMITTANCE_DIRECT, transmittance_diffuse=WINDOW_TRANSMITTANCE_DIFFUSE):
    # 시점별로 칸과 무관한 값(태양 방향, 창문별 SKY 여부, 직사/산란 PPFD 세기)을 먼저 계산.
    # 창문 보정 계수는 칸과 무관하므로 여기서 한 번에 곱한다.
    steps = []
    for _, t in solar_df.iterrows():
        az, el = t["azimuth_deg"], t["elevation_deg"]
        open_sources = [s for s in sources if lookup_sky(s.resolved_sky, az, el) == 1]
        # μmol/m^2/s (fdirect=1일 때, 수평면, 창문 통과 후)
        direct_ppfd = t["dni"] * math.sin(math.radians(el)) * K_PPFD * transmittance_direct
        diffuse_ppfd = t["dhi"] * K_PPFD * transmittance_diffuse  # μmol/m^2/s (vwin=1일 때, 창문 통과 후)
        steps.append((sun_direction(az, el, x_axis_azimuth_deg), open_sources, direct_ppfd, diffuse_ppfd))
    # μmol/m^2 (vwin=1일 때, 창문 통과 후)
    diffuse_energy_per_vwin = float((solar_df["dhi"] * K_PPFD * DT_SEC).sum()) * transmittance_diffuse

    series = None
    if series_cells is not None:
        n_rows, n_cols = len(cells), (len(cells[0]) if cells else 0)
        series = {
            key: [[[None] * n_cols for _ in range(n_rows)] for _ in range(len(steps))]
            for key in ("direct_ppfd", "diffuse_ppfd")
        }

    direct_dli: list[list[float | None]] = []
    diffuse_dli: list[list[float | None]] = []
    for r, row in enumerate(cells):
        direct_row: list[float | None] = []
        diffuse_row: list[float | None] = []
        for c, cell in enumerate(row):
            if cell is None:
                direct_row.append(None)
                diffuse_row.append(None)
                continue
            p = (cell.x, cell.y, cell.z)
            want = series is not None and (series_cells == "all" or (r, c) in series_cells)

            acc_direct = 0.0
            for k, (d, open_sources, direct_ppfd, _) in enumerate(steps):
                lit = direct_ppfd > 0 and any(_passes_window(p, d, s, walls) for s in open_sources)
                if lit:
                    acc_direct += direct_ppfd * DT_SEC
                if want:
                    series["direct_ppfd"][k][r][c] = round(direct_ppfd, 1) if lit else 0.0

            vwin = sum(vwindow_with_walls(cell, s, x_axis_azimuth_deg, walls) for s in sources)
            vwin = min(vwin, 1.0)  # 안전장치 (정상이면 창문끼리 샘플 Ray가 겹치지 않아 1을 넘지 않음)
            acc_diffuse = diffuse_energy_per_vwin * vwin
            if want:
                for k, step in enumerate(steps):
                    series["diffuse_ppfd"][k][r][c] = round(step[3] * vwin, 1)

            # μmol/m^2 -> mol/m^2(DLI)
            direct_row.append(round(acc_direct / 1_000_000, 2))
            diffuse_row.append(round(acc_diffuse / 1_000_000, 2))
        direct_dli.append(direct_row)
        diffuse_dli.append(diffuse_row)
    return direct_dli, diffuse_dli, series


def average_light_results(light_results: list[dict], label: str) -> dict:
    """여러 날짜의 light_result를 칸별로 평균낸 하나의 light_result로 합침 (알고리즘 PDF 9.4장).

    하루치 DLI는 그날 날씨에 따라 들쭉날쭉하므로, 실제 추천에는 여러 날짜(예: 계절 대표일들)의
    평균을 쓰는 게 더 안정적이라는 게 PDF 취지. room_id/grid는 첫 번째 결과 걸 그대로 쓰고, "date"
    자리에는 날짜 하나 대신 평균 대상(label, 예: "가을 평균(2025-09~11, 6일)")을 넣음.
    """
    rows = light_results[0]["grid"]["rows"]
    cols = light_results[0]["grid"]["cols"]
    n = len(light_results)

    def _avg(key: str) -> list[list[float]]:
        return [
            [round(sum(lr[key][r][c] for lr in light_results) / n, 2) for c in range(cols)]
            for r in range(rows)
        ]

    direct_dli = _avg("direct_dli")
    diffuse_dli = _avg("diffuse_dli")
    total_dli = [
        [round(direct_dli[r][c] + diffuse_dli[r][c], 2) for c in range(cols)] for r in range(rows)
    ]

    result = dict(light_results[0])
    result["date"] = label
    result["direct_dli"] = direct_dli
    result["diffuse_dli"] = diffuse_dli
    result["total_dli"] = total_dli
    return result
