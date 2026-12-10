export type Device = { id: string; name: string; type: string };
export type ClientMessage =
  | { type: 'signal'; to: string; data: unknown }
  | { type: 'pair-create' }
  | { type: 'pair-join'; code: string };
export type ServerMessage =
  | { type: 'hello'; device: Device }
  | { type: 'peers'; peers: Device[] }
  | { type: 'signal'; from: string; data: unknown }
  | { type: 'error'; message: string }
  | { type: 'pair-code'; code: string; expiresAt: number }
  | { type: 'pair-peer'; device: Device }
  | { type: 'pair-ended'; deviceId: string }
  | { type: 'pair-error'; message: string };
