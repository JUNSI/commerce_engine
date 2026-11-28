const fs = require('fs');
const path = require('path');

const servicesDir = path.resolve(__dirname, '../services');
const dirs = fs.readdirSync(servicesDir);

let fixed = 0;

for (const dir of dirs) {
  const ymlPath = path.join(servicesDir, dir, 'src/main/resources/application.yml');
  if (!fs.existsSync(ymlPath)) continue;

  let content = fs.readFileSync(ymlPath, 'utf8');
  const lines = content.split('\n');

  const springIndices = [];
  lines.forEach((line, idx) => {
    if (line.trim() === 'spring:') springIndices.push(idx);
  });

  if (springIndices.length <= 1) continue;

  // Merge all subsequent spring blocks into the first one
  const firstSpringEnd = springIndices[1]; // start of second spring block
  const before = lines.slice(0, firstSpringEnd);
  const after = lines.slice(firstSpringEnd + 1); // skip second 'spring:' line

  // Remove empty lines at end of before, and at start of after
  while (before.length > 0 && before[before.length - 1].trim() === '') before.pop();
  while (after.length > 0 && after[0].trim() === '') after.shift();

  const newLines = [...before, '', ...after];
  fs.writeFileSync(ymlPath, newLines.join('\n') + '\n');
  fixed++;
}

console.log(`Fixed ${fixed} files`);
