(function(root, factory) {
    if (typeof module === 'object' && module.exports) {
        module.exports = factory();
    } else {
        root.FormulaCalculator = factory();
    }
}(typeof globalThis !== 'undefined' ? globalThis : this, function() {
    'use strict';

    function parseExpression(expression, resolveValue, collectReferences, allowDivisionByZero) {
        var tokens = [];
        var index = 0;
        while (index < expression.length) {
            if (/\s/.test(expression[index])) {
                index++;
                continue;
            }
            if (expression[index] === '[') {
                var closingIndex = expression.indexOf(']', index + 1);
                if (closingIndex === -1) {
                    throw new Error('Unclosed subtest reference');
                }
                var name = expression.substring(index + 1, closingIndex).trim();
                if (!name) {
                    throw new Error('Subtest reference cannot be empty');
                }
                tokens.push({ type: 'reference', value: name });
                if (collectReferences) collectReferences.add(name);
                index = closingIndex + 1;
                continue;
            }
            var numberMatch = expression.substring(index).match(/^(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?/);
            if (numberMatch) {
                tokens.push({ type: 'number', value: Number(numberMatch[0]) });
                index += numberMatch[0].length;
                continue;
            }
            if ('+-*/()'.indexOf(expression[index]) !== -1) {
                tokens.push({ type: expression[index], value: expression[index] });
                index++;
                continue;
            }
            throw new Error('Unexpected character in formula: ' + expression[index]);
        }

        var position = 0;
        function peek(type) {
            return position < tokens.length && tokens[position].type === type;
        }
        function consume(type) {
            if (!peek(type)) {
                throw new Error('Expected "' + type + '" in formula');
            }
            return tokens[position++].value;
        }
        function expressionValue() {
            var result = termValue();
            while (peek('+') || peek('-')) {
                var operator = tokens[position++].type;
                var right = termValue();
                result = operator === '+' ? result + right : result - right;
            }
            return result;
        }
        function termValue() {
            var result = factorValue();
            while (peek('*') || peek('/')) {
                var operator = tokens[position++].type;
                var right = factorValue();
                if (operator === '/' && right === 0) {
                    if (allowDivisionByZero) {
                        result = 0;
                        continue;
                    }
                    var divisionError = new Error('Division by zero');
                    divisionError.code = 'DIVISION_BY_ZERO';
                    throw divisionError;
                }
                result = operator === '*' ? result * right : result / right;
            }
            return result;
        }
        function factorValue() {
            if (peek('+')) {
                position++;
                return factorValue();
            }
            if (peek('-')) {
                position++;
                return -factorValue();
            }
            if (peek('number')) {
                return consume('number');
            }
            if (peek('reference')) {
                return resolveValue(consume('reference'));
            }
            if (peek('(')) {
                position++;
                var value = expressionValue();
                consume(')');
                return value;
            }
            throw new Error('Expected a number, subtest reference, or parenthesized expression');
        }

        if (tokens.length === 0) {
            throw new Error('Formula cannot be empty');
        }
        var result = expressionValue();
        if (position !== tokens.length) {
            throw new Error('Unexpected token in formula');
        }
        if (!Number.isFinite(result)) {
            throw new Error('Formula result is not finite');
        }
        return result;
    }

    function parseNumericResult(value, componentName) {
        var text = value == null ? '' : String(value).trim();
        if (!text) return 0;
        var normalized = text.replace(/,/g, '.');
        if (!/^[+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?$/.test(normalized)) {
            throw new Error('Subtest "' + componentName + '" must have a numeric result');
        }
        var numericValue = Number(normalized);
        if (!Number.isFinite(numericValue)) {
            throw new Error('Subtest "' + componentName + '" has a non-finite result');
        }
        return numericValue;
    }

    function componentMap(components) {
        var byName = new Map();
        components.forEach(function(component) {
            var name = String(component.name || '').trim();
            if (!name) return;
            if (!byName.has(name)) byName.set(name, component);
        });
        return byName;
    }

    function validateComponents(components) {
        var formulas = components.filter(function(component) {
            return String(component.formula || '').trim();
        });
        if (formulas.length === 0) return;

        var nameCounts = new Map();
        components.forEach(function(component) {
            var name = String(component.name || '').trim();
            if (name) nameCounts.set(name, (nameCounts.get(name) || 0) + 1);
        });
        var byName = componentMap(components);
        var references = new Map();
        formulas.forEach(function(component) {
            var formula = String(component.formula || '').trim();
            if (nameCounts.get(component.name) > 1) {
                throw new Error('Calculated subtest name "' + component.name + '" is ambiguous');
            }
            if (!String(component.referenceRange || '').trim()
                    || String(component.referenceRange).trim() === '-') {
                throw new Error('Calculated subtest "' + component.name + '" needs a normal range');
            }
            var names = new Set();
            parseExpression(formula, function() { return 0; }, names, true);
            names.forEach(function(name) {
                var dependency = byName.get(name);
                if (!dependency) {
                    throw new Error('Unknown subtest "' + name + '" in formula for "' + component.name + '"');
                }
                if (nameCounts.get(name) > 1) {
                    throw new Error('Subtest name "' + name + '" is ambiguous in this test group');
                }
                if (!String(dependency.referenceRange || '').trim()
                        || String(dependency.referenceRange).trim() === '-') {
                    throw new Error('Subtest "' + name + '" needs a normal range to be used in a formula');
                }
            });
            references.set(component.name, Array.from(names));
        });

        var visiting = new Set();
        var visited = new Set();
        function visit(name) {
            if (visiting.has(name)) {
                throw new Error('Formula dependencies cannot contain a cycle at "' + name + '"');
            }
            if (visited.has(name)) return;
            visiting.add(name);
            (references.get(name) || []).forEach(visit);
            visiting.delete(name);
            visited.add(name);
        }
        references.forEach(function(unused, name) {
            visit(name);
        });
    }

    function evaluateComponents(components) {
        validateComponents(components);
        if (!components.some(function(component) {
            return String(component.formula || '').trim();
        })) return new Map();
        var byName = componentMap(components);
        var results = new Map();
        var evaluating = new Set();

        function evaluate(name) {
            if (results.has(name)) return results.get(name);
            var component = byName.get(name);
            if (!component) {
                throw new Error('Unknown subtest "' + name + '" in formula');
            }
            var formula = String(component.formula || '').trim();
            if (!formula) {
                var inputValue = parseNumericResult(component.resultValue, name);
                results.set(name, inputValue);
                return inputValue;
            }
            if (evaluating.has(name)) {
                throw new Error('Formula dependencies cannot contain a cycle at "' + name + '"');
            }
            evaluating.add(name);
            var value;
            try {
                value = parseExpression(formula, evaluate);
            } catch (error) {
                if (error.code !== 'DIVISION_BY_ZERO') throw error;
                value = 0;
            }
            evaluating.delete(name);
            results.set(name, value);
            return value;
        }

        components.forEach(function(component) {
            if (String(component.formula || '').trim()) {
                evaluate(component.name);
            }
        });
        return results;
    }

    return {
        validateComponents: validateComponents,
        evaluateComponents: evaluateComponents
    };
}));
