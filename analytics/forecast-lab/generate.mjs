export const version = 'synthetic-commercial-v1';
export const tiers = { 1: [100, 365], 2: [500, 1095] };
export const seeds = [171, 503, 997];

export function generate(skus, days, seed) {
    let state = seed >>> 0;
    const random = () => ((state = (Math.imul(state, 1664525) + 1013904223) >>> 0) / 2 ** 32);
    const observed = [], truth = [];
    for (let sku = 0; sku < skus; sku++) {
        const category = sku % 5, environment = ['weak', 'moderate', 'complex'][sku % 3];
        const level = 10 + random() * 50;
        const launch = sku % 4 === 0 ? Math.floor(random() * days * .85) : 0;
        for (let day = 0; day < days; day++) {
            const released = day >= launch;
            const held = released && random() < .04;
            const stockout = random() < .09;
            const campaign = day % 91 < 10 ? 1 + sku % 3 : 0;
            const seasonal = Math.sin(2 * Math.PI * day / (category % 2 ? 365 : 7));
            const trend = sku % 6 === 0 ? 1 - .7 * day / days : 1;
            const effect = environment === 'weak' ? 0 : environment === 'moderate' ? category * 2 : category * seasonal * 3;
            const uplift = campaign ? Math.round(4 * Math.sqrt(campaign)) : 0;
            const demand = Math.max(0, Math.round(level * trend * (1 + .22 * seasonal) + effect + uplift + (random() - .5) * 12));
            const supply = stockout ? 0 : 100;
            const sold = released && !held ? Math.min(demand, supply) : 0;
            observed.push({ sku, day, recorded: day + 1 + (random() < .12 ? 3 : 0), category, launch,
                released, held, stockout, campaign, supply, unitCost: 4000 + category * 700,
                returns: Math.floor(sold * random() * .1), sales: random() < .05 ? null : sold, environment });
            truth.push({ sku, day, demand, uplift });
        }
    }
    return { observed, truth };
}
