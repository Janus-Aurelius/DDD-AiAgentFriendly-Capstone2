import { GraphQLError } from 'graphql';

const uuid = value => typeof value === 'string'
    && /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value);
const object = value => value !== null && typeof value === 'object' && !Array.isArray(value);
const subjectFields = ['familyId', 'skuId', 'categoryId'];
const versions = ['familyVersion', 'skuVersion', 'schemaVersion'];
const denied = () => ({ code: 'DENIED' });
const unavailable = () => ({ code: 'UNAVAILABLE' });

function typed(attribute) {
    if (!object(attribute) || Object.keys(attribute).some(key => !['type', 'value', 'unit'].includes(key))
        || (attribute.unit != null && (typeof attribute.unit !== 'string' || !attribute.unit.trim()))) return false;
    if (attribute.type === 'NUMBER') return typeof attribute.value === 'number' && Number.isFinite(attribute.value);
    if (attribute.type === 'STRING') return typeof attribute.value === 'string';
    return attribute.type === 'BOOLEAN' && typeof attribute.value === 'boolean';
}

// Isolated adapter. The boundary supplies the authenticated caller's scoped subject and token.
export function nativeProposalProvider({ endpoint, credential, scopeId, subject, fetcher = fetch }) {
    const origin = new URL(endpoint);
    if (origin.protocol !== 'http:' || origin.hostname !== '127.0.0.1' || !origin.port
        || origin.pathname !== '/' || origin.search || origin.hash || origin.username || origin.password
        || !subjectFields.every(field => uuid(subject[field]))) throw new Error('Expected an isolated PIM scope');
    const boundSubject = Object.fromEntries(subjectFields.map(field => [field, subject[field]]));
    const send = (path, input, signal = AbortSignal.timeout(2000)) => fetcher(new URL(path, origin), {
        method: 'POST', redirect: 'error', signal,
        headers: { authorization: credential, 'content-type': 'application/json' },
        body: JSON.stringify(input)
    });
    return {
        async product(principal, scope, signal) {
            if (scope !== scopeId || !principal?.scopes?.includes(scope)
                || !principal.permissions?.includes('pim:read')) return null;
            const result = await send('/working', boundSubject, signal);
            if (result.status === 401 || result.status === 403) {
                throw new GraphQLError('Resource unavailable', { extensions: { code: 'DENIED' } });
            }
            if (!result.ok) throw new Error('Working context unavailable');
            const working = await result.json();
            const target = working?.target;
            if (!object(target) || subjectFields.some(field => target[field] !== boundSubject[field])
                || !versions.every(field => Number.isSafeInteger(target[field]) && target[field] >= 0)
                || !object(working.definitions)) throw new Error('Working context contract mismatch');
            return {
                skuId: target.skuId, revision: String(target.familyVersion), categoryId: target.categoryId,
                schemaVersion: String(target.schemaVersion),
                definitions: working.definitions,
                proposalTarget: working.proposalSubmissionGranted === true ? target : null
            };
        },
        category(principal, scope, categoryId, version, signal, product) {
            if (scope !== scopeId || !principal?.scopes?.includes(scope)
                || !principal.permissions?.includes('pim:schema') || categoryId !== boundSubject.categoryId
                || version !== product?.schemaVersion) return null;
            return { id: categoryId, version, attributes: Object.entries(product.definitions)
                .map(([key, { type, required, unit }]) => ({ key, type, required, unit })) };
        },
        async submitProposal(principal, scope, input) {
            if (scope !== scopeId || !principal?.scopes?.includes(scope)
                || !principal.permissions?.includes('pim:propose')) return denied();
            if (!object(input) || Object.keys(input).some(key => !['key', 'target', 'evidenceId', 'diff', 'confidence'].includes(key))
                || !uuid(input.key) || !uuid(input.evidenceId) || !object(input.target) || !object(input.diff)) {
                return { code: 'INVALID_INPUT' };
            }
            if (input.confidence != null && (!Number.isFinite(input.confidence)
                || input.confidence < 0 || input.confidence > 1)) return { code: 'INVALID_INPUT' };
            if (subjectFields.some(field => input.target[field] !== boundSubject[field])) return denied();
            if (Object.keys(input.target).length !== subjectFields.length + versions.length
                || !versions.every(field => Number.isSafeInteger(input.target[field]) && input.target[field] >= 0)
                || !Object.keys(input.diff).length || !Object.values(input.diff).every(typed)) return { code: 'INVALID_INPUT' };
            try {
                const response = await send('/proposals', input);
                if (response.status === 401 || response.status === 403) return denied();
                if (response.status === 409) return { code: 'CONFLICT', recovery: 'REFRESH_WORKING_CONTEXT' };
                if (response.status === 422) return { code: 'INVALID_INPUT' };
                if (response.status !== 200) return unavailable();
                const receipt = await response.json();
                if (!uuid(receipt.id) || receipt.status !== 'PENDING_REVIEW') return unavailable();
                return { code: 'OK', receipt: { id: receipt.id, status: receipt.status } };
            } catch {
                return unavailable();
            }
        }
    };
}
