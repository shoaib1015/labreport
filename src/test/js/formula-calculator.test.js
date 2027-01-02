const assert = require('node:assert/strict');
const test = require('node:test');
const { evaluateComponents, validateComponents } =
    require('../../main/resources/web/js/formula-calculator.js');

function component(name, resultValue, formula) {
    return {
        name,
        resultValue,
        formula: formula || '',
        referenceRange: '0-100'
    };
}

test('evaluates each supported operation and standard precedence', () => {
    const results = evaluateComponents([
        component('A', '12'),
        component('B', '3'),
        component('Sum', '', '[A] + [B]'),
        component('Difference', '', '[A] - [B]'),
        component('Product', '', '[A] * [B]'),
        component('Quotient', '', '[A] / [B]'),
        component('Precedence', '', '[A] + [B] * 2')
    ]);

    assert.equal(results.get('Sum'), 15);
    assert.equal(results.get('Difference'), 9);
    assert.equal(results.get('Product'), 36);
    assert.equal(results.get('Quotient'), 4);
    assert.equal(results.get('Precedence'), 18);
});

test('resolves chained dependencies and uses zero for missing input', () => {
    const results = evaluateComponents([
        component('A', ''),
        component('B', '5'),
        component('C', '', '[A] + [B]'),
        component('D', '', '[C] * 2')
    ]);

    assert.equal(results.get('C'), 5);
    assert.equal(results.get('D'), 10);
});

test('returns zero for division by zero', () => {
    const results = evaluateComponents([
        component('A', '12'),
        component('B', '0'),
        component('C', '', '[A] / [B] + 9')
    ]);

    assert.equal(results.get('C'), 0);
});

test('rejects cycles, unknown references, and targets without normal ranges', () => {
    assert.throws(() => validateComponents([
        component('A', '', '[B] + 1'),
        component('B', '', '[A] + 1')
    ]), /cycle/);

    assert.throws(() => validateComponents([
        component('A', '', '[Missing] + 1')
    ]), /Unknown subtest/);

    const noRange = component('A', '', '[B] + 1');
    noRange.referenceRange = '-';
    assert.throws(() => validateComponents([noRange]), /needs a normal range/);
});
