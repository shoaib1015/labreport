// Sort select options while preserving a leading placeholder option.
(function(){
  function isPlaceholderOption(opt) {
    if (!opt) return false;
    var v = (opt.value || '').trim();
    var t = (opt.text || '').trim();
    if (v === '') return true; // empty value placeholder
    if (/^select/i.test(t)) return true;
    if (/^choose/i.test(t)) return true;
    if (/^loading/i.test(t)) return true;
    return false;
  }

  function sortSelectOptions(select) {
    if (!select || !(select instanceof HTMLSelectElement)) return;
    var opts = Array.from(select.options);
    if (opts.length <= 1) return;

    // preserve leading placeholder options (one only)
    var leading = [];
    if (isPlaceholderOption(opts[0])) {
      leading.push(opts[0]);
      opts = opts.slice(1);
    }

    // Sort remaining options by visible text (case-insensitive, locale-aware)
    opts.sort(function(a,b){
      return a.text.localeCompare(b.text, undefined, {sensitivity: 'base'});
    });

    // Rebuild options
    select.innerHTML = '';
    leading.concat(opts).forEach(function(o){
      select.appendChild(o);
    });
  }

  function sortAllSelects() {
    var selects = document.querySelectorAll('select');
    selects.forEach(function(s){
      // skip selects explicitly opting out
      if (s.hasAttribute('data-no-sort')) return;
      sortSelectOptions(s);
    });
  }

  function addSearchableSelectStyles() {
    if (document.getElementById('searchableSelectStyles')) return;
    var style = document.createElement('style');
    style.id = 'searchableSelectStyles';
    style.textContent = [
      '.searchable-select { position: relative; display: block; width: 100%; min-width: 0; }',
      '.searchable-select::after { content: ""; position: absolute; top: 50%; right: 13px; width: 7px; height: 7px; border-right: 2px solid #667085; border-bottom: 2px solid #667085; transform: translateY(-70%) rotate(45deg); transition: transform .12s ease; pointer-events: none; }',
      '.searchable-select.is-open::after { transform: translateY(-25%) rotate(225deg); }',
      '.searchable-select .searchable-select-input { display: block; box-sizing: border-box; width: 100%; min-width: 0; min-height: 36px; padding: 8px 34px 8px 10px; border: 1px solid #cbd5e0; border-radius: 4px; background: #fff; color: inherit; font: inherit; cursor: text; }',
      '.searchable-select .searchable-select-input:focus { outline: none; border-color: #2c5282; box-shadow: 0 0 4px rgba(44, 82, 130, .2); }',
      '.searchable-select.is-disabled::after { border-color: #a0a7b1; }',
      '.searchable-select.is-disabled .searchable-select-input { background: #f3f4f6; cursor: not-allowed; }',
      '.searchable-select-native { display: none !important; }',
      '.searchable-select-options { position: absolute; top: 100%; left: 0; right: 0; z-index: 10000; max-height: 240px; overflow-y: auto; margin: 2px 0 0; padding: 4px 0; list-style: none; background: #fff; border: 1px solid #aab4c0; border-radius: 4px; box-shadow: 0 4px 12px rgba(0,0,0,.16); }',
      '.searchable-select-options[hidden] { display: none; }',
      '.searchable-select-option { padding: 7px 10px; cursor: pointer; }',
      '.searchable-select-option[aria-selected="true"], .searchable-select-option.is-active { background: #e8f0fb; }',
      '.searchable-select-empty { padding: 7px 10px; color: #666; }',
      '.searchable-select-input:disabled { cursor: not-allowed; }'
    ].join('\n');
    (document.head || document.documentElement).appendChild(style);
  }

  function selectedOption(select) {
    return select.selectedIndex >= 0 ? select.options[select.selectedIndex] : null;
  }

  function initializeSearchableSelect(select) {
    if (!select || !(select instanceof HTMLSelectElement)
        || select.dataset.searchableReady === 'true') {
      return;
    }

    var isMultiple = select.multiple;
    var associatedLabels = Array.from(select.labels || []);
    var inputLabel = associatedLabels.map(function(label) {
      return label.textContent.trim();
    }).filter(Boolean).join(' ');
    if (!inputLabel) {
      var formGroup = select.closest('.form-group');
      var groupLabel = formGroup && formGroup.querySelector('label');
      if (groupLabel) inputLabel = groupLabel.textContent.trim();
    }
    if (!inputLabel && select.previousElementSibling
        && select.previousElementSibling.tagName.toLowerCase() === 'label') {
      inputLabel = select.previousElementSibling.textContent.trim();
    }

    addSearchableSelectStyles();
    select.dataset.searchableReady = 'true';

    var wrapper = document.createElement('div');
    wrapper.className = 'searchable-select';
    if (select.style.flex) wrapper.style.flex = select.style.flex;
    if (select.style.minWidth) wrapper.style.minWidth = select.style.minWidth;
    select.parentNode.insertBefore(wrapper, select);
    wrapper.appendChild(select);
    select.classList.add('searchable-select-native');
    select.tabIndex = -1;
    select.setAttribute('aria-hidden', 'true');

    var input = document.createElement('input');
    input.type = 'text';
    input.className = (select.className.replace(/\bsearchable-select-native\b/g, '') + ' searchable-select-input').trim();
    input.autocomplete = 'off';
    input.spellcheck = false;
    input.setAttribute('role', 'combobox');
    input.setAttribute('aria-autocomplete', 'list');
    input.setAttribute('aria-expanded', 'false');
    input.setAttribute('aria-haspopup', 'listbox');
    input.required = select.required;
    input.disabled = select.disabled;
    var accessibleLabel = select.getAttribute('aria-label') || inputLabel
      || select.name || select.id || 'Options';
    input.setAttribute('aria-label', accessibleLabel);
    input.title = select.title || 'Click to choose or type to search ' + accessibleLabel;
    if (select.getAttribute('aria-describedby')) {
      input.setAttribute('aria-describedby', select.getAttribute('aria-describedby'));
    }
    if (select.id) input.id = select.id + '-search';
    wrapper.insertBefore(input, select);

    var list = document.createElement('div');
    list.className = 'searchable-select-options';
    list.id = 'searchable-select-list-' + Math.random().toString(36).slice(2);
    list.setAttribute('role', 'listbox');
    if (isMultiple) list.setAttribute('aria-multiselectable', 'true');
    list.hidden = true;
    input.setAttribute('aria-controls', list.id);
    wrapper.appendChild(list);

    var query = '';
    var activeIndex = -1;
    var filteredOptions = [];
    var filteredSelectOptions = [];
    var isRequired = select.required;

    function updateDisabledAndRequired() {
      input.disabled = select.disabled;
      wrapper.classList.toggle('is-disabled', input.disabled);
      input.required = isRequired;
      select.required = false;
      updateValidity();
    }

    function updateValidity() {
      var option = selectedOption(select);
      var hasSelection = isMultiple
        ? Array.from(select.selectedOptions).some(function(selected) { return selected.value !== ''; })
        : option && option.value !== '';
      input.setCustomValidity(isRequired && !hasSelection
        ? 'Select an option from the list.' : '');
    }

    function syncInput() {
      if (isMultiple && !list.hidden) {
        updateValidity();
        return;
      }
      var option = selectedOption(select);
      if (isMultiple) {
        input.value = Array.from(select.selectedOptions)
          .filter(function(selected) { return selected.value !== ''; })
          .map(function(selected) { return selected.text; })
          .join(', ');
      } else {
        input.value = option && option.value !== '' ? option.text : '';
      }
      input.placeholder = option && option.value === ''
        ? option.text + ' - type to search' : 'Type to search or select...';
      updateValidity();
    }

    function closeList(restoreValue) {
      list.hidden = true;
      wrapper.classList.remove('is-open');
      input.setAttribute('aria-expanded', 'false');
      input.removeAttribute('aria-activedescendant');
      query = '';
      activeIndex = -1;
      if (restoreValue) syncInput();
    }

    function setActive(index) {
      if (!filteredOptions.length) {
        activeIndex = -1;
        input.removeAttribute('aria-activedescendant');
        return;
      }
      activeIndex = (index + filteredOptions.length) % filteredOptions.length;
      if (filteredSelectOptions[activeIndex].disabled) {
        var step = index >= activeIndex ? 1 : -1;
        for (var attempts = 0; attempts < filteredOptions.length; attempts++) {
          activeIndex = (activeIndex + step + filteredOptions.length) % filteredOptions.length;
          if (!filteredSelectOptions[activeIndex].disabled) break;
        }
        if (filteredSelectOptions[activeIndex].disabled) {
          activeIndex = -1;
          input.removeAttribute('aria-activedescendant');
          return;
        }
      }
      Array.from(list.children).forEach(function(option, optionIndex) {
        option.classList.toggle('is-active', optionIndex === activeIndex);
      });
      input.setAttribute('aria-activedescendant', filteredOptions[activeIndex].id);
      filteredOptions[activeIndex].scrollIntoView({ block: 'nearest' });
    }

    function chooseOption(option) {
      if (!option || option.disabled) return;
      if (isMultiple) {
        option.selected = !option.selected;
        select.dispatchEvent(new Event('input', { bubbles: true }));
        select.dispatchEvent(new Event('change', { bubbles: true }));
        renderOptions();
        input.focus();
        return;
      }
      var changed = select.value !== option.value;
      select.value = option.value;
      closeList(false);
      syncInput();
      if (changed) {
        select.dispatchEvent(new Event('input', { bubbles: true }));
        select.dispatchEvent(new Event('change', { bubbles: true }));
      }
      input.focus();
    }

    function renderOptions() {
      list.textContent = '';
      filteredOptions = [];
      filteredSelectOptions = [];
      var normalizedQuery = query.trim().toLocaleLowerCase();
      var matches = Array.from(select.options).map(function(option, index) {
        var text = option.text.toLocaleLowerCase();
        var position = normalizedQuery ? text.indexOf(normalizedQuery) : 0;
        var rank = !normalizedQuery || text === normalizedQuery
          ? 0 : (position === 0 ? 1 : 2);
        return { option: option, index: index, position: position, rank: rank };
      }).filter(function(match) {
        return match.position >= 0;
      }).sort(function(left, right) {
        return left.rank - right.rank || left.index - right.index;
      });

      matches.forEach(function(match) {
        var option = match.option;
        var item = document.createElement('div');
        item.className = 'searchable-select-option';
        item.id = list.id + '-option-' + filteredOptions.length;
        item.setAttribute('role', 'option');
        item.setAttribute('aria-selected', String(option.selected));
        item.setAttribute('aria-disabled', String(option.disabled));
        item.textContent = option.text;
        if (option.disabled) {
          item.style.color = '#888';
          item.style.cursor = 'not-allowed';
        }
        item.addEventListener('mousedown', function(event) {
          event.preventDefault();
        });
        item.addEventListener('click', function() {
          chooseOption(option);
        });
        list.appendChild(item);
        filteredOptions.push(item);
        filteredSelectOptions.push(option);
      });
      if (!filteredOptions.length) {
        var empty = document.createElement('div');
        empty.className = 'searchable-select-empty';
        empty.textContent = 'No matching options';
        empty.setAttribute('role', 'status');
        list.appendChild(empty);
      }
      activeIndex = -1;
      input.removeAttribute('aria-activedescendant');
    }

    function openList() {
      if (input.disabled) return;
      query = '';
      input.value = '';
      input.placeholder = 'Type to search or select...';
      list.hidden = false;
      wrapper.classList.add('is-open');
      input.setAttribute('aria-expanded', 'true');
      renderOptions();
    }

    input.addEventListener('focus', openList);
    input.addEventListener('click', function() {
      if (list.hidden) openList();
    });
    input.addEventListener('input', function() {
      query = input.value;
      updateValidity();
      if (list.hidden) {
        list.hidden = false;
        input.setAttribute('aria-expanded', 'true');
      }
      renderOptions();
    });
    input.addEventListener('keydown', function(event) {
      if (event.key === 'ArrowDown') {
        event.preventDefault();
        if (list.hidden) openList();
        setActive(activeIndex + 1);
      } else if (event.key === 'ArrowUp') {
        event.preventDefault();
        if (list.hidden) openList();
        setActive(activeIndex < 0 ? filteredOptions.length - 1 : activeIndex - 1);
      } else if (event.key === 'Enter' && !list.hidden) {
        event.preventDefault();
        chooseOption(filteredSelectOptions[activeIndex >= 0 ? activeIndex : 0]);
      } else if (event.key === 'Escape' && !list.hidden) {
        event.preventDefault();
        closeList(true);
      }
    });
    input.addEventListener('blur', function() {
      window.setTimeout(function() {
        if (!wrapper.contains(document.activeElement)) closeList(true);
      }, 0);
    });
    select.addEventListener('change', function() {
      syncInput();
      if (!list.hidden) renderOptions();
    });

    associatedLabels.forEach(function(label) {
      label.addEventListener('click', function(event) {
        event.preventDefault();
        input.focus();
      });
      if (select.id && label.htmlFor === select.id) label.htmlFor = input.id;
    });

    if (select.form) {
      select.form.addEventListener('reset', function() {
        window.setTimeout(function() {
          closeList(true);
        }, 0);
      });
    }

    var selectObserver = new MutationObserver(function() {
      if (select.hasAttribute('required')) isRequired = select.required;
      updateDisabledAndRequired();
      syncInput();
      if (!list.hidden) renderOptions();
    });
    selectObserver.observe(select, { childList: true, subtree: true, characterData: true, attributes: true });

    var valueDescriptor = Object.getOwnPropertyDescriptor(HTMLSelectElement.prototype, 'value');
    if (valueDescriptor && valueDescriptor.get && valueDescriptor.set) {
      Object.defineProperty(select, 'value', {
        configurable: true,
        enumerable: valueDescriptor.enumerable,
        get: function() {
          return valueDescriptor.get.call(select);
        },
        set: function(value) {
          valueDescriptor.set.call(select, value);
          syncInput();
          if (!list.hidden) renderOptions();
        }
      });
    }

    syncInput();
    updateDisabledAndRequired();
  }

  function initializeAllSearchableSelects(root) {
    if (!root) return;
    if (root instanceof HTMLSelectElement) initializeSearchableSelect(root);
    if (root.querySelectorAll) {
      root.querySelectorAll('select').forEach(initializeSearchableSelect);
    }
  }

  var documentObserver = new MutationObserver(function(records) {
    records.forEach(function(record) {
      record.addedNodes.forEach(function(node) {
        if (node.nodeType === 1) initializeAllSearchableSelects(node);
      });
    });
  });

  function initializeSelectEnhancements() {
    sortAllSelects();
    initializeAllSearchableSelects(document);
    if (document.body) {
      documentObserver.observe(document.body, { childList: true, subtree: true });
    }
  }

  // Expose utility globally for dynamic usage
  window.sortSelectOptions = sortSelectOptions;
  window.sortAllSelects = sortAllSelects;

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', initializeSelectEnhancements);
  } else {
    setTimeout(initializeSelectEnhancements, 0);
  }
})();
