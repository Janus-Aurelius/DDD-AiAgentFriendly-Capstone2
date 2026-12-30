import { readFileSync } from 'node:fs';
import { executeTool } from './contract.mjs';
import { laboratory, principal } from './fixture.mjs';

const { request, authority = {}, now = 10 } = JSON.parse(readFileSync(0, 'utf8'));
const { state, provider } = laboratory();
Object.assign(state, authority);
console.log(JSON.stringify(await executeTool(request, principal, provider, now)));
