export type Role = 'user' | 'assistant';
export type MsgKind = 'text' | 'image' | 'audio' | 'file' | 'status';

export interface ChatMessage {
  id: string;
  role: Role;
  kind: MsgKind;
  content: string;
  /** 模型思考/推理过程（可折叠展示） */
  thinking?: string;
  /** 思考是否已结束（开始输出正文后为 true） */
  thinkingDone?: boolean;
  /** 思考面板是否展开 */
  thinkingOpen?: boolean;
  fileName?: string;
  mediaUrl?: string;
  error?: boolean;
}

export interface ChatSession {
  id: string;
  title: string;
  updatedAt: number;
  messages: ChatMessage[];
}

export interface ChatHistoryState {
  sessions: ChatSession[];
  activeSessionId: string;
}
