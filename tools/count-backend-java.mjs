import { readdir, readFile } from 'node:fs/promises';
import { resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const sourceRoot = fileURLToPath(new URL('../backend/src/main/java/', import.meta.url));
const javaTokens = /"""[\s\S]*?"""|"(?:\\.|[^"\\\r\n])*"|'(?:\\.|[^'\\\r\n])*'|\/\/[^\r\n]*|\/\*[\s\S]*?\*\//g;

const files = (await readdir(sourceRoot, { recursive: true }))
  .filter(name => name.endsWith('.java'))
  .sort();
let total = 0;
let totalWithoutTextBlocks = 0;
for (const file of files) {
  const source = await readFile(resolve(sourceRoot, file), 'utf8');
  const withoutComments = source.replace(javaTokens, token => {
    if (token.startsWith('//') || token.startsWith('/*')) {
      return token.replace(/[^\r\n]/g, '');
    }
    return token;
  });
  const lines = withoutComments.split(/\r?\n/).filter(line => line.trim()).length;
  const withoutTextBlocks = withoutComments.replace(javaTokens, token =>
    token.startsWith('"""') ? token.replace(/[^\r\n]/g, '') : token);
  totalWithoutTextBlocks += withoutTextBlocks.split(/\r?\n/).filter(line => line.trim()).length;
  total += lines;
  console.log(`${file}  ${lines}`);
}
console.log(`TOTAL (${files.length} files)  ${total}`);
console.log(`TOTAL excluding text blocks (including embedded SQL)  ${totalWithoutTextBlocks}`);
