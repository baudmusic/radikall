/**
 * 粘贴进来的 key 先清理再用：手机上复制常带空格、换行、零宽字符，中文输入法下标点可能是全角，
 * 也有人连「Bearer」或引号一起复制。设置页和引擎都用这里的函数，所以单独放，不进引擎 chunk。
 */
export function normalizeKey(raw: string): string {
  return raw
    .replace(/[！-～]/g, (c) => String.fromCharCode(c.charCodeAt(0) - 0xfee0))
    .replace(/[\s­​-‏⁠﻿]/g, "")
    .replace(/^["'`“”‘’「」『』]+|["'`“”‘’「」『』]+$/g, "")
    .replace(/^bearer(?=[a-z]{2,3}-)/i, "");
}

/** key 的形状，验证失败时给用户对照控制台用；只露开头 3 位和末尾 4 位。 */
export interface KeyShape {
  length: number;
  head: string;
  tail: string;
  /** 打码显示的 key（控制台列表里的 sk-abc****wxyz），手机上长按选中文字常会复制到这个。 */
  masked: boolean;
  /** 还剩中文或其他非 ASCII 字符：放不进请求头。 */
  nonAscii: boolean;
}

export function keyShape(key: string): KeyShape {
  return {
    length: [...key].length,
    head: [...key].slice(0, 3).join(""),
    tail: key.length > 12 ? [...key].slice(-4).join("") : "",
    masked: /[*•●·…]|\.{3}/.test(key),
    nonAscii: /[^\x21-\x7e]/.test(key),
  };
}
