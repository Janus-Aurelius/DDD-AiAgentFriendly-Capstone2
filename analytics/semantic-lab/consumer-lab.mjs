import { readFileSync } from 'node:fs';
import { describeSemantics, discoverSemantics, executeQuery, invokeCapability, publication } from './semantic.mjs';
import { governedGoldLab } from './governed-gold-lab.mjs';
import { nativeProposalProvider } from './native-proposal.mjs';

const input = readFileSync(0, 'utf8');
if (Buffer.byteLength(input) > 4096) throw new Error('Input exceeds lab budget');
const { operation, request } = JSON.parse(input);
const operational = process.env.PIM_SEMANTIC_PROPOSAL_INPUT
    ? JSON.parse(process.env.PIM_SEMANTIC_PROPOSAL_INPUT) : null;
const lab = operational ? {
    caller: { scopes: ['native-proposal-test'], permissions: ['pim:read', 'pim:schema', 'pim:propose'] },
    provider: nativeProposalProvider({
        endpoint: operational.endpoint, credential: 'Bearer submit-fixture',
        scopeId: 'native-proposal-test', subject: operational.request.target
    })
} : await governedGoldLab();
const { caller, provider } = lab;
let result;
switch (operation) {
    case 'discoverSemantics':
        result = discoverSemantics({ ...publication, ...request }, caller);
        if (result.code === 'OK' && !operational) {
            result.target = { scopeId: lab.scopeId, version: lab.version, targetAt: lab.anchor.targetAt };
        }
        break;
    case 'describeSemantics':
        result = describeSemantics(request, caller);
        break;
    case 'executeQuery':
        result = await executeQuery(request, caller, provider);
        break;
    case 'evaluateScenario':
        result = await invokeCapability({ ...request, id: 'analytics:scenario', version: 1 }, caller, provider);
        break;
    case 'submitProposal':
        result = operational ? await invokeCapability({ ...request, id: 'pim:propose', version: 1 }, caller, provider)
            : { code: 'DENIED' };
        break;
    default:
        result = { code: 'DENIED' };
}
process.stdout.write(JSON.stringify(result));
