#!/usr/bin/env node
/**
 * Generates TypeScript API clients from OpenAPI specs.
 * v2.0: minimal implementation using openapi-generator-cli or swagger-codegen.
 */
const { execSync } = require('child_process');
const fs = require('fs');
const path = require('path');

const SPECS_DIR = path.join(__dirname, '../../contracts/openapi');
const OUTPUT_DIR = path.join(__dirname, '../src/generated');

function generate() {
    if (!fs.existsSync(OUTPUT_DIR)) {
        fs.mkdirSync(OUTPUT_DIR, { recursive: true });
    }

    if (!fs.existsSync(SPECS_DIR)) {
        console.log(`Specs directory not found: ${SPECS_DIR}, skipping generation`);
        process.exit(0);
    }

    const specs = fs.readdirSync(SPECS_DIR).filter(f => f.endsWith('.yaml') || f.endsWith('.yml'));
    if (specs.length === 0) {
        console.log('No OpenAPI specs found, skipping generation');
        process.exit(0);
    }

    for (const spec of specs) {
        const name = path.basename(spec, path.extname(spec));
        const out = path.join(OUTPUT_DIR, name);
        console.log(`Generating client for ${spec} -> ${out}`);
        try {
            execSync(`npx openapi-generator-cli generate -i ${path.join(SPECS_DIR, spec)} -g typescript-fetch -o ${out}`,
                { stdio: 'inherit' });
        } catch (e) {
            console.error(`Failed to generate client for ${spec}: ${e.message}`);
            process.exit(1);
        }
    }
}

generate();
