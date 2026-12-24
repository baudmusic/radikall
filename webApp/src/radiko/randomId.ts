/** 32 位十六进制的随机编号，radiko 的几个接口要。不用 crypto.randomUUID：局域网的 http 地址、旧一点的浏览器里没有它。 */
export const randomId = (): string => [...crypto.getRandomValues(new Uint8Array(16))].map((byte) => byte.toString(16).padStart(2, "0")).join("");
