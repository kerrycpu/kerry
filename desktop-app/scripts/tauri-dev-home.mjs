/**
 * 以「球 + 主界面」方式启动 Tauri 开发模式。
 * 通过 OPEN_HOME=1 通知 Rust（避免 `tauri dev -- --home` 被误传给 cargo）。
 */
import { spawn } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const env = { ...process.env, OPEN_HOME: '1' };
const child = spawn('npx', ['tauri', 'dev'], {
  cwd: root,
  env,
  stdio: 'inherit',
  shell: true,
});

child.on('exit', (code, signal) => {
  if (signal) process.kill(process.pid, signal);
  process.exit(code ?? 1);
});
