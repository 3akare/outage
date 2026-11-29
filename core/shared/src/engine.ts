// Types shared by the detection engine, the Worker and the simulator.
// Spec: .kiro/specs/detection-engine/design.md section 6. Counts and numbers only in explanations (R13.2).

export type EventType = 'ARMED' | 'DISARMED' | 'UNPLUG' | 'BATTERY_FULL' | 'REPLUG';
export type Confidence = 'HIGH' | 'LOW';

/** One event as the engine sees it. `eventTimeMs` is event time (see event-time.md). */
export type EngineEvent = {
  installId: string;
  seq: number;
  type: EventType;
  eventTimeMs: number;
  confidence: Confidence;
  schedulingDelayMs?: number | null;
  /**
   * Phone clues on an UNPLUG (ADR 0064, detection-engine R18). Optional; absent means "no clue" and the engine behaves
   * exactly as before. They only scale the drop's evidence inside the window statistic, within a cap; they never change
   * k, n, eligibility or the minimum k of a level. Clues on other event types are accepted and ignored.
   */
  wifi?: 'DROPPED' | 'STAYED' | 'NONE';
  motion?: 'STILL' | 'MOVED';
  /** Simulated events are counted and ignored by the engine (R14). */
  simulated?: boolean;
};

/** Answer to "Was that you?": YES = "Yes, wake me when it's back", NO = "No, I unplugged it". */
export type LabelAnswer = 'YES' | 'NO';
export type Label = { installId: string; unplugSeq: number; answer: LabelAnswer; simulated?: boolean };

export type Level = 'NORMAL' | 'POSSIBLE' | 'CONFIRMED';
export type OutageLevel = 'POSSIBLE' | 'CONFIRMED';
export type HintKind = 'NEIGHBOR' | 'LINKED' | 'MANUAL';

/** Hints from other scopes, assembled by the cell actor (R7.1). */
export type Context = {
  neighbors: { level: Level; maxK: number; linked: boolean }[];
  manualReports: number;
};

export type Thresholds = {
  possible: { minK: number; maxP: number };
  confirmed: { minK: number; maxP: number };
  minArmedForConfirm: number;
  weightCut: number;
};

export type Explanation = {
  k: number;
  n: number;
  excludedNoisy: number;
  lambdaPerSec: number;
  muValue: number;
  p: number;
  /**
   * Clue-weighted drop count the p-value was computed from (ADR 0064, R18), present only when it differs from k.
   * Recompute: p = P(X >= evidence | Poisson muValue), the regularized incomplete gamma for a non-integer value.
   * An aggregate number: never per install, never a clue itself.
   */
  evidence?: number;
  windowMs: number;
  thresholds: Thresholds;
  raisedBy?: HintKind;
  confidence: { high: number; low: number };
  restore?: { d: number; quorum: number; replugs: number; wrMs: number; p95SampleCount: number; p95Ms: number };
};

export type DecisionKind = 'OPENED' | 'RAISED' | 'RESTORED' | 'ENDED_UNKNOWN';
export type OutageStatus = 'OPEN' | 'RESTORED' | 'ENDED_UNKNOWN';

export type Decision = {
  outageId: string;
  kind: DecisionKind;
  level: OutageLevel;
  status: OutageStatus;
  decisionTimeMs: number;
  startMs: number;
  restoredAtMs?: number;
  explanation: Explanation;
};
