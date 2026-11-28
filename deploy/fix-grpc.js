const fs = require('fs');
const path = require('path');

const servicesDir = path.resolve(__dirname, '../services');
const dirs = fs.readdirSync(servicesDir);

let fixed = 0;

for (const dir of dirs) {
  const ymlPath = path.join(servicesDir, dir, 'src/main/resources/application.yml');
  if (!fs.existsSync(ymlPath)) continue;

  let content = fs.readFileSync(ymlPath, 'utf8');
  const pkgDir = dir.replace(/-/g, '');
  const hasGrpcImpl = fs.existsSync(path.join(servicesDir, dir, 'src/main/java/com/deepcommerce', pkgDir, 'adapter/grpc'));

  if (hasGrpcImpl) {
    const match = content.match(/grpc:\s*\n\s*server:\s*\n\s*port:\s*(\d+)/);
    if (match) {
      const oldPort = parseInt(match[1]);
      const newPort = oldPort > 65535 ? 19081 : oldPort + 1000;
      content = content.replace(/(grpc:\s*\n\s*server:\s*\n\s*port:\s*)\d+/, `$1${newPort}`);
      fs.writeFileSync(ymlPath, content);
      console.log(`Fixed ${dir} grpc port: ${oldPort} -> ${newPort}`);
      fixed++;
    }
  } else {
    const lines = content.split('\n');
    const grpcIdx = lines.findIndex(l => l.trim() === 'grpc:');
    if (grpcIdx >= 0) {
      let endIdx = grpcIdx + 1;
      while (endIdx < lines.length && (lines[endIdx].trim() === '' || lines[endIdx].startsWith(' '))) {
        endIdx++;
      }
      lines.splice(grpcIdx, endIdx - grpcIdx);
      // Remove trailing empty lines
      while (lines.length > 0 && lines[lines.length - 1].trim() === '') lines.pop();
      fs.writeFileSync(ymlPath, lines.join('\n') + '\n');
      console.log(`Removed grpc config from ${dir}`);
      fixed++;
    }
  }
}

console.log(`Fixed ${fixed} files`);
