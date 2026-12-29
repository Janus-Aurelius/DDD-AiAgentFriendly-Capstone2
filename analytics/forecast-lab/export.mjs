import { generate, seeds, tiers } from './generate.mjs';
const tier = Number(process.argv[2]);
if (!tiers[tier]) throw new Error('Choose approved tier 1 or 2');
const { observed } = generate(...tiers[tier], seeds[0]);
const fields = ['sku', 'day', 'recorded', 'category', 'released', 'held', 'stockout', 'campaign', 'supply', 'unitCost', 'returns', 'sales'];
for (let start = 0; start < observed.length; start += 2000) {
    const batch = observed.slice(start, start + 2000).map(row =>
        fields.map(key => row[key] ?? '\\N').join('\t')).join('\n') + '\n';
    if (!process.stdout.write(batch)) await new Promise(resolve => process.stdout.once('drain', resolve));
}
