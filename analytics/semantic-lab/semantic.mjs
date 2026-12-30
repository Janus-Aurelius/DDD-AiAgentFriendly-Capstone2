import { readFileSync } from 'node:fs';
import { createHash } from 'node:crypto';
import Ajv from 'ajv';
import { buildSchema, execute, getOperationAST, GraphQLError, isObjectType, parse, printType, validate } from 'graphql';

const read = name => readFileSync(new URL(name, import.meta.url), 'utf8');
const manifest = JSON.parse(read('./catalog.v1.json'));
const sdl = read('./schema.graphql');
const schema = buildSchema(sdl);
const validatePublication = new Ajv({ strict: false }).compile(JSON.parse(read('./catalog.schema.json')));
const permits = (principal, permission) => principal?.permissions?.includes(permission) === true;
const scopeAllowed = (principal, scope) => principal?.scopes?.includes(scope) === true;
const failure = code => ({ code });
const denied = () => { throw new GraphQLError('Resource unavailable', { extensions: { code: 'DENIED' } }); };
const invalid = code => { throw new GraphQLError('Query cannot be satisfied', { extensions: { code } }); };
// Compare published descriptions to the independently enforced resolver grants.
const resolverPermissions = new Map([
    ['Query.analyticalSku', 'analytics:read'],
    ['Query.product', 'pim:read'],
    ['Product.category', 'pim:schema'],
    ['Product.forecast', 'analytics:read'],
    ['Product.metric', 'analytics:read'],
    ['AnalyticalSku.forecast', 'analytics:read'],
    ['AnalyticalSku.metric', 'analytics:read']
]);

export function publish(candidate) {
    if (!validatePublication(candidate)) throw new Error('Invalid publication');
    const entries = new Map(candidate.records.map(record => [record.id, record]));
    if (entries.size !== candidate.records.length) throw new Error('Duplicate semantic ID');
    for (const record of entries.values()) {
        const references = [record.dataset, record.field, record.source, record.target,
            ...(record.relationships ?? []).map(relation => relation.target)].filter(Boolean);
        if (references.some(ref => !entries.has(ref))) throw new Error('Unresolved semantic reference');
        if (record.kind === 'Binding') {
            const segments = record.coordinate.split('.');
            const [type, field] = segments;
            const owner = schema.getType(type);
            if (segments.length !== 2 || !isObjectType(owner) || !Object.hasOwn(owner.getFields(), field)
                || record.schemaRevision !== candidate.revision) throw new Error('Binding drift');
            if (resolverPermissions.get(record.coordinate) !== record.permission
                || entries.get(record.target).permission !== record.permission) {
                throw new Error('Binding permission drift');
            }
        }
        if (record.kind === 'Metric' && entries.get(record.field).dataset !== record.dataset) {
            throw new Error('Incompatible metric field');
        }
    }
    return createHash('sha256').update(JSON.stringify(candidate)).update('\0').update(sdl).digest('hex');
}

const digest = publish(manifest);
const byId = new Map(manifest.records.map(record => [record.id, record]));
const capabilityHandlers = new Map([
    ['pim:propose', 'submitProposal'],
    ['analytics:scenario', 'evaluateScenario']
]);
const budget = Object.freeze({ page: 8, describe: 4, bytes: 4096, fields: 40, depth: 5, timeoutMs: 2000 });
const pinned = request => request.revision === manifest.revision && request.digest === digest;
export const publication = Object.freeze({ revision: manifest.revision, digest });

export function discoverSemantics(request, principal) {
    const { scopeId, terms = '', offset = 0, first = budget.page } = request;
    if (!scopeAllowed(principal, scopeId)) return failure('DENIED');
    if (!pinned(request)) return failure('STALE');
    if (typeof terms !== 'string' || terms.length > 120 || !Number.isInteger(offset) || offset < 0
        || !Number.isInteger(first) || first < 1 || first > budget.page) return failure('INVALID_INPUT');
    const matches = manifest.records.filter(r => permits(principal, r.permission)
        && (r.id + ' ' + r.name).toLowerCase().includes(terms.toLowerCase()));
    return { code: 'OK', ...publication, records: matches.slice(offset, offset + first)
        .map(({ id, version, kind, name }) => ({ id, version, kind, name })),
        nextOffset: offset + first < matches.length ? offset + first : null };
}

export function describeSemantics(request, principal) {
    if (!scopeAllowed(principal, request.scopeId)) return failure('DENIED');
    if (!pinned(request)) return failure('STALE');
    if (!Array.isArray(request.refs) || request.refs.length < 1 || request.refs.length > budget.describe
        || request.refs.some(ref => !ref || typeof ref.id !== 'string' || !Number.isInteger(ref.version))) {
        return failure('INVALID_INPUT');
    }
    const records = request.refs.map(ref => byId.get(ref.id));
    if (records.some(record => !record || !permits(principal, record.permission))) return failure('UNKNOWN');
    if (records.some((record, i) => record.version !== request.refs[i].version)) return failure('STALE');
    const result = records.map(({ relationships, ...record }) => {
        const visible = ref => permits(principal, byId.get(ref)?.permission) && byId.has(ref);
        for (const key of ['dataset', 'field', 'source', 'target']) {
            if (record[key] && !visible(record[key])) delete record[key];
        }
        if (relationships) record.relationships = relationships.filter(relation => visible(relation.target));
        if (record.coordinate) {
            const [type, field] = record.coordinate.split('.');
            const parent = schema.getType(type);
            // Expose only the approved coordinate. Other field definitions require their own binding.
            const body = printType(parent).split('\n').find(line => line.trimStart().startsWith(field + ':')
                || line.trimStart().startsWith(field + '('));
            record.schemaFragment = 'type ' + type + ' {\n' + body + '\n}';
        }
        return record;
    });
    return { code: 'OK', ...publication, records: result };
}

function queryWithinBudget(document, operation) {
    const fragments = new Map(document.definitions.filter(d => d.kind === 'FragmentDefinition')
        .map(d => [d.name.value, d.selectionSet]));
    let count = 0;
    function visit(selectionSet, depth) {
        if (depth > budget.depth) return false;
        return selectionSet.selections.every(selection => {
            if (++count > budget.fields) return false;
            if (selection.name?.value.startsWith('__')) return false;
            if (selection.kind === 'FragmentSpread') return visit(fragments.get(selection.name.value), depth);
            return !selection.selectionSet || visit(selection.selectionSet, depth + 1);
        });
    }
    return visit(operation.selectionSet, 1);
}

export async function executeQuery(request, principal, provider) {
    if (!pinned(request)) return failure('STALE');
    if (!scopeAllowed(principal, request.scopeId)) return failure('DENIED');
    if (typeof request.document !== 'string' || Buffer.byteLength(request.document) > budget.bytes
        || (request.variables && Buffer.byteLength(JSON.stringify(request.variables)) > budget.bytes)) {
        return failure('INVALID_INPUT');
    }
    let document;
    try { document = parse(request.document, { maxTokens: 800 }); } catch { return failure('INVALID_QUERY'); }
    const operation = getOperationAST(document, request.operationName);
    if (operation?.operation !== 'query' || validate(schema, document, undefined, { maxErrors: 8 }).length
        || !queryWithinBudget(document, operation)) return failure('INVALID_QUERY');

    const scope = request.scopeId;
    const require = permission => { if (!permits(principal, permission)) denied(); };
    const signal = AbortSignal.timeout(budget.timeoutMs);
    async function forecast(version) {
        require('analytics:read');
        const value = await provider.forecast(principal, scope, version, signal);
        if (!value || value.version !== version) invalid('UNKNOWN');
        return value;
    }
    const metricRecord = byId.get('analytics:expectedDemand');
    function page(values, first, after) {
        if (!Number.isInteger(first) || !Number.isInteger(after) || first < 1 || first > budget.page || after < 0) {
            invalid('INVALID_INPUT');
        }
        return values.slice(after, after + first);
    }
    const analyticalReads = {
        forecast: (_, { version }) => forecast(version),
        eligibility: () => {
            require('analytics:eligibility');
            return provider.eligibility(principal, scope, signal);
        },
        metric: async (_, { input }) => {
            require('analytics:read');
            if (input.metricId !== metricRecord.id || !metricRecord.aggregations.includes(input.aggregation)
                || !metricRecord.dimensions.includes(input.dimension)) invalid('INVALID_METRIC');
            const value = await forecast(input.forecastVersion);
            if (value.targetAt !== input.targetAt) invalid('INCOMPATIBLE_PERIOD');
            if (value.stale) invalid('STALE');
            return { units: value.units, evidenceId: value.evidenceId, forecastVersion: value.version };
        }
    };
    const resolvers = {
        Query: {
            product: async (_, { scopeId }) => {
                require('pim:read');
                if (scopeId !== scope) denied();
                return provider.product(principal, scope, signal);
            },
            analyticalSku: (_, { scopeId }) => {
                require('analytics:read');
                if (scopeId !== scope) denied();
                return provider.analyticalIdentity(principal, scope, signal);
            },
            metrics: (_, { first, after }) => {
                require('analytics:read');
                return page([metricRecord], first, after);
            }
        },
        AnalyticalSku: analyticalReads,
        Category: {
            attributes: (category, { first, after }) => {
                require('pim:schema');
                return page(category.attributes, first, after);
            }
        },
        Product: {
            category: async product => {
                require('pim:schema');
                return provider.category(principal, scope, product.categoryId, product.schemaVersion, signal, product);
            },
            proposalTarget: product => {
                require('pim:propose');
                return product.proposalTarget;
            },
            ...analyticalReads
        }
    };
    let onAbort;
    try {
        const result = await Promise.race([
            execute({
                schema, document, operationName: request.operationName, variableValues: request.variables,
                fieldResolver: (source, args, _, info) => {
                    const resolver = resolvers[info.parentType.name]?.[info.fieldName];
                    return resolver ? resolver(source, args) : source?.[info.fieldName];
                }
            }),
            new Promise(resolve => {
                onAbort = () => resolve({ errors: [new GraphQLError('Deadline elapsed', { extensions: { code: 'UNAVAILABLE' } })] });
                signal.addEventListener('abort', onAbort, { once: true });
            })
        ]);
        return { code: result.errors ? 'QUERY_ERROR' : 'OK', ...publication, data: result.data,
            errors: result.errors?.map(error => ({ code: error.extensions.code ?? 'UNAVAILABLE', path: error.path })) };
    } finally {
        if (onAbort) signal.removeEventListener('abort', onAbort);
    }
}

export async function invokeCapability(request, principal, provider) {
    if (!pinned(request)) return failure('STALE');
    const record = byId.get(request.id);
    if (record?.kind !== 'Capability' || !scopeAllowed(principal, request.scopeId)
        || !permits(principal, record.permission)) return failure('DENIED');
    if (record.version !== request.version) return failure('STALE');
    const handler = capabilityHandlers.get(request.id);
    if (!handler) return failure('UNAVAILABLE');
    const operation = provider[handler];
    if (typeof operation !== 'function') return failure('UNAVAILABLE');
    // Providers must validate arguments, revisions, approval, grants and current authority themselves.
    try { return await operation.call(provider, principal, request.scopeId, request.input); }
    catch { return failure('UNAVAILABLE'); }
}
