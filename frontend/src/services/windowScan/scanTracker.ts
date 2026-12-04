import { signedDelta } from '../orientation/headingMath';

/**
 * 창밖 스캔 진행 추적기 (React / 센서 / 카메라와 무관한 순수 로직). 스캔 범위는 DEFAULT_SCAN_CONFIG.targetAngle.
 *
 * - 진행 각도는 '기준 시작선'(창문 정면 − targetAngle/2)에서 잰다. 시작 순간 그 선에서 얼마나 떨어져 있었는지를
 *   start()의 startOffset으로 받아, 시작 위치가 조금 어긋나도 촬영 지점은 기준선 + captureStep·n에 맞춘다.
 * - 매 샘플마다 직전 방위각과의 부호 있는 차이를 누적해 0°/360° 경계를 넘어도 연속적으로 추적한다.
 * - 왼쪽 → 오른쪽(시계 방향, 방위각 증가) 이동만 진행으로 인정한다.
 * - n번째 사진은 진행 각도가 captureStep·n에 닿으면 찍는다. 촬영이 조금 늦어도 다음 지점은 밀리지 않는다.
 */

export interface ScanTrackerConfig {
  /** 완료 각도 */
  targetAngle: number;
  /** 촬영 간격 (°) */
  captureStep: number;
  /** 이만큼 되돌아가면 "반대 방향" 경고 (°) */
  reverseThreshold: number;
  /** 이 속도(°/s)를 넘으면 "너무 빠름" 경고 */
  maxSpeed: number;
  /** 촬영 시 휴대폰을 위로 드는 목표 각도 (°, 수평 0 · 위쪽 +). 세로 화각 ≈70° 기준 고도 약 −5°~65°를 촬영 */
  targetPitch: number;
  /** 목표 각도에서 이만큼 벗어나면 "기울기" 안내 (°, 안내만 하고 촬영은 막지 않는다) */
  pitchTolerance: number;
}

/**
 * 스캔 범위 = 창문 정면 기준 ±targetAngle/2.
 * 120°면 정면 −60°~+60°를 15° 간격으로 9장. 세로 사진 가로 화각(약 38°)의 절반씩 양옆이 더 찍혀
 * 실제로는 정면 ±79° 정도까지 담긴다. 180°로 되돌리려면 이 값만 바꾸면 된다(서버 장수 규칙도 같이).
 */
export const DEFAULT_SCAN_CONFIG: ScanTrackerConfig = {
  targetAngle: 120,
  captureStep: 15,
  reverseThreshold: 6,
  maxSpeed: 32,
  targetPitch: 30,
  // 데모 안정화(11/25 멘토링): 기울기는 서버가 검사하지 않으므로 크게 벗어날 때만 안내한다
  pitchTolerance: 15,
};

/** 현재 피치가 목표 각도 허용 범위를 벗어났는지 */
export function isPitchOff(pitch: number, config: ScanTrackerConfig = DEFAULT_SCAN_CONFIG): boolean {
  return Math.abs(pitch - config.targetPitch) > config.pitchTolerance;
}

export type ScanWarning = 'reverse' | 'tooFast' | null;

export interface ScanTrackerSnapshot {
  startAzimuth: number;
  currentAzimuth: number;
  /** 누적 회전 각도 (음수 가능) */
  unwrapped: number;
  /** 화면 표시용 진행 각도 (0 ~ target) */
  progress: number;
  /** 지금까지 도달한 최대 진행 각도 */
  maxProgress: number;
  /** 각속도 (°/s, smoothing 적용) */
  speed: number;
  warning: ScanWarning;
  completed: boolean;
}

export class ScanTracker {
  private startAzimuth = 0;
  private lastAzimuth = 0;
  private lastTimestamp = 0;
  /** 시작 지점부터 실제로 돈 각도 */
  private unwrapped = 0;
  private maxProgress = 0;
  private speed = 0;
  /** 시작 지점이 기준 시작선보다 오른쪽(+)·왼쪽(−)으로 떨어진 각도 */
  private offset = 0;
  /** 다음에 찍을 사진 번호 (0부터) */
  private nextSlot = 0;

  constructor(readonly config: ScanTrackerConfig = DEFAULT_SCAN_CONFIG) {}

  /**
   * @param startOffset 시작 방위각이 기준 시작선(창문 정면 − targetAngle/2)보다 오른쪽으로 떨어진 각도.
   *   0이면 시작 지점을 기준선으로 본다.
   */
  start(azimuth: number, timestamp: number, startOffset = 0) {
    this.startAzimuth = azimuth;
    this.lastAzimuth = azimuth;
    this.lastTimestamp = timestamp;
    this.unwrapped = 0;
    this.maxProgress = 0;
    this.speed = 0;
    this.offset = startOffset;
    this.nextSlot = 0;
  }

  /** 기준 시작선부터 잰 진행 각도 (시작선 왼쪽이면 음수) */
  private get aligned() {
    return this.unwrapped + this.offset;
  }

  /** 마지막 사진 번호 (120° · 15° 간격이면 8 → 9장) */
  private get lastSlot() {
    return Math.round(this.config.targetAngle / this.config.captureStep);
  }

  update(azimuth: number, timestamp: number): ScanTrackerSnapshot {
    const delta = signedDelta(this.lastAzimuth, azimuth);
    const dt = Math.max(0.001, (timestamp - this.lastTimestamp) / 1000);
    this.lastAzimuth = azimuth;
    this.lastTimestamp = timestamp;
    this.unwrapped += delta;

    const instant = Math.abs(delta) / dt;
    this.speed = this.speed + 0.3 * (instant - this.speed);

    // 되돌아감 경고는 시작 지점 기준 실제 회전으로 판단한다
    this.maxProgress = Math.max(this.maxProgress, this.unwrapped, 0);

    let warning: ScanWarning = null;
    if (this.unwrapped < this.maxProgress - this.config.reverseThreshold || this.unwrapped < -this.config.reverseThreshold) {
      warning = 'reverse';
    } else if (this.speed > this.config.maxSpeed) {
      warning = 'tooFast';
    }

    return this.snapshot(warning);
  }

  snapshot(warning: ScanWarning = null): ScanTrackerSnapshot {
    const progress = Math.max(0, this.aligned);
    return {
      startAzimuth: this.startAzimuth,
      currentAzimuth: this.lastAzimuth,
      unwrapped: this.unwrapped,
      progress: Math.min(progress, this.config.targetAngle),
      maxProgress: this.maxProgress,
      speed: this.speed,
      warning,
      completed: this.aligned >= this.config.targetAngle,
    };
  }

  /** 지금 촬영해야 하는지 (다음 촬영 지점 captureStep·n에 닿았는지) */
  shouldCapture(): boolean {
    return this.nextSlot <= this.lastSlot && this.aligned >= this.nextSlot * this.config.captureStep;
  }

  /** 완료 시점에 끝 지점(targetAngle) 사진이 아직 없으면 한 장 더 */
  needsFinalCapture(): boolean {
    return this.nextSlot <= this.lastSlot;
  }

  markCaptured() {
    this.nextSlot += 1;
  }

  /** 기준 시작선부터 잰 진행 각도 (0 이상) */
  get currentProgress() {
    return Math.max(0, this.aligned);
  }

  /** 기준 시작선부터 잰 스캔 범위 */
  get scannedAngle() {
    return this.aligned;
  }
}
