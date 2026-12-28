/*
 * Copyright Thoughtworks, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

/*
 * Added to HTML artifacts by IsolatedHtmlPage. Browsers do not allow isolated pages to use storage or cookies, and many
 * reports fail to display if trying to do so throws an error. Gives them storage which lasts until the page is closed.
 */
(function () {
  class TemporaryStorage {
    get length() {
      return Object.keys(this).length;
    }

    key(index) {
      return Object.keys(this)[index] ?? null;
    }

    getItem(key) {
      return Object.hasOwn(this, key) ? this[key] : null;
    }

    setItem(key, value) {
      this[key] = String(value);
    }

    removeItem(key) {
      delete this[key];
    }

    clear() {
      Object.keys(this).forEach((key) => delete this[key]);
    }
  }

  function replaceIfBlocked(owner, property, value) {
    try {
      owner[property];
    } catch {
      Object.defineProperty(owner, property, {value, writable: true});
    }
  }

  replaceIfBlocked(window, "localStorage", new TemporaryStorage());
  replaceIfBlocked(window, "sessionStorage", new TemporaryStorage());
  replaceIfBlocked(document, "cookie", "");

  document.currentScript.remove();
})();
