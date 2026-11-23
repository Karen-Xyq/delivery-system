import { spawnSync } from 'node:child_process';
import { access, mkdir, readFile, rename, rm, writeFile } from 'node:fs/promises';
import { fileURLToPath } from 'node:url';
import { join } from 'node:path';

const root = fileURLToPath(new URL('../', import.meta.url));
const version = '10.26.1';
const jarName = `checkstyle-${version}-all.jar`;
const jar = join(root, 'tools', jarName);
const downloadUrl = `https://github.com/checkstyle/checkstyle/releases/download/checkstyle-${version}/${jarName}`;
const report = join(root, 'out', 'checkstyle.xml');

async function ensureTool(offline) {
  try {
    await access(jar);
    return;
  } catch (error) {
    if (error.code !== 'ENOENT') throw error;
  }
  if (offline) {
    throw new Error(`缺少 ${jarName}。请下载到 tools/：\n${downloadUrl}`);
  }
  console.log(`首次运行：从 Checkstyle 官方发行页下载 ${version}。`);
  const temporary = `${jar}.download`;
  try {
    const response = await fetch(downloadUrl, { signal: AbortSignal.timeout(30_000) });
    if (!response.ok) throw new Error(`下载失败：HTTP ${response.status}`);
    await writeFile(temporary, Buffer.from(await response.arrayBuffer()));
    await rename(temporary, jar);
  } catch (error) {
    throw new Error(`无法准备 Checkstyle（${error.message}）。请手动下载到 tools/：\n${downloadUrl}`);
  } finally {
    await rm(temporary, { force: true });
  }
}

function java(args, capture = false) {
  const result = spawnSync('java', args, {
    cwd: root,
    encoding: 'utf8',
    windowsHide: true,
    stdio: capture ? 'pipe' : 'inherit',
  });
  if (result.error) throw result.error;
  if (result.signal) throw new Error(`Checkstyle 被信号 ${result.signal} 中断`);
  return result;
}

async function main() {
  const args = process.argv.slice(2);
  if (args.includes('--help')) {
    console.log('用法：node tools/check-java-style.mjs [--offline]');
    console.log(`检查 backend/src/main/java，使用 Checkstyle ${version} 内置的 Google 规则。`);
    console.log('首次运行自动下载；--offline 仅使用本地 JAR。结果写入 out/checkstyle.xml。');
    return;
  }
  if (args.some(arg => arg !== '--offline')) throw new Error('未知参数，请使用 --help 查看用法');
  await mkdir(join(root, 'out'), { recursive: true });
  await rm(report, { force: true });
  await ensureTool(args.includes('--offline'));
  const toolVersion = java(['-jar', jar, '--version'], true);
  if (toolVersion.status !== 0 || !toolVersion.stdout.includes(`Checkstyle version: ${version}`)) {
    throw new Error(`需要官方 Checkstyle ${version} 完整 JAR，请检查 ${jar}`);
  }
  const result = java([
    '-jar', jar,
    '-c', '/google_checks.xml',
    '-p', join(root, 'config', 'checkstyle.properties'),
    '-f', 'xml',
    '-o', report,
    join(root, 'backend', 'src', 'main', 'java'),
  ]);
  const xml = await readFile(report, 'utf8');
  const violations = (xml.match(/<error\s/g) ?? []).length;
  if (result.status !== 0 || violations > 0 || !xml.includes('</checkstyle>')) {
    throw new Error(`Checkstyle 未通过：${violations} 项报告；退出码 ${result.status}。详情：${report}`);
  }
  console.log(`PASS: Checkstyle ${version} Google 规则，0 项违规。报告：${report}`);
}

main().catch(error => {
  console.error(error.message);
  process.exitCode = 1;
});
