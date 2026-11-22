/* Presentation helpers. Orders and stock are owned by the Java service. */
(function (global) {
  'use strict';
  const roles = {customer: '顾客', merchant: '商家', rider: '配送员', admin: '平台管理员'};
  const campusInputTime = value => new Date(value + 8 * 60 * 60 * 1000).toISOString().slice(0, 16);
  global.FoodModel = {
    roles,
    campusInputTime,
    date: value => campusInputTime(value).slice(0, 10),
    copy: value => JSON.parse(JSON.stringify(value)),
    uid: prefix => prefix + (global.crypto.randomUUID?.()
      || Array.from(global.crypto.getRandomValues(new Uint32Array(4)), n => n.toString(16)).join('-')),
    now: state => state.serverNow + Date.now() - state.receivedAt,
    status: order => order.status
  };
})(window);
