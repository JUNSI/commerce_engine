import puppeteer from 'puppeteer';
const browser = await puppeteer.launch({ headless: true, args: ['--no-sandbox'] });
const page = await browser.newPage();
await page.setViewport({ width: 1440, height: 900 });
await page.evaluateOnNewDocument(() => {
  localStorage.setItem('access_token', 'eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiJhZG1pbiIsInJvbGVzIjpbIkFETUlOIiwiT1BFUkFUT1IiXSwidXNlcl9pZCI6MX0.signature');
  localStorage.setItem('user_roles', JSON.stringify(["ADMIN","OPERATOR"]));
  localStorage.setItem('user_id', '1');
});
await page.goto('http://localhost:5173/oc/aftersales', { waitUntil: 'networkidle2', timeout: 30000 });
await page.waitForTimeout(3000);
await page.screenshot({ path: '/Users/parker.chen/Documents/Deli/deep_commerce/snapshot/aftersales-layout.png', fullPage: false });

await page.goto('http://localhost:5173/oc/stores', { waitUntil: 'networkidle2', timeout: 30000 });
await page.waitForTimeout(3000);
await page.screenshot({ path: '/Users/parker.chen/Documents/Deli/deep_commerce/snapshot/stores-layout.png', fullPage: false });

await browser.close();
console.log('Screenshots saved');
