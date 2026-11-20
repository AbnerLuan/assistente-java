package br.com.confirmia.assistente.nucleo;

/**
 * O {@code _interno} do rede_segura.py sobre o {@code ipaddress} do Python 3.13: is_loopback, is_private, is_link_local,
 * is_multicast, is_reserved e is_unspecified, mais CGNAT (IPv4), NAT64 (64:ff9b::/96 e 64:ff9b:1::/48), 6to4 e site-local.
 * IPv6 mapeado vale como o IPv4 de dentro. Recebe 4 bytes (IPv4) ou 16 (IPv6).
 */
final class FaixasDeIp {

	private FaixasDeIp() {
	}

	static boolean interno(byte[] ip) {
		if (ip.length == 16) {
			boolean mapeado = true;
			for (int i = 0; i < 10; i++) {
				mapeado &= ip[i] == 0;
			}
			if (mapeado && ip[10] == (byte) 0xFF && ip[11] == (byte) 0xFF) {
				return internoV4(((ip[12] & 0xFF) << 24) | ((ip[13] & 0xFF) << 16) | ((ip[14] & 0xFF) << 8) | (ip[15] & 0xFF));
			}
			return internoV6(ip);
		}
		return internoV4(((ip[0] & 0xFF) << 24) | ((ip[1] & 0xFF) << 16) | ((ip[2] & 0xFF) << 8) | (ip[3] & 0xFF));
	}

	private static boolean v4(int ip, int rede, int bits) {
		int mascara = bits == 0 ? 0 : -1 << (32 - bits);
		return (ip & mascara) == (rede & mascara);
	}

	private static int v4(int a, int b, int c, int d) {
		return (a << 24) | (b << 16) | (c << 8) | d;
	}

	private static boolean internoV4(int ip) {
		boolean privado = v4(ip, v4(0, 0, 0, 0), 8) || v4(ip, v4(10, 0, 0, 0), 8) || v4(ip, v4(127, 0, 0, 0), 8)
				|| v4(ip, v4(169, 254, 0, 0), 16) || v4(ip, v4(172, 16, 0, 0), 12)
				|| (v4(ip, v4(192, 0, 0, 0), 24) && ip != v4(192, 0, 0, 9) && ip != v4(192, 0, 0, 10))
				|| v4(ip, v4(192, 0, 0, 170), 31) || v4(ip, v4(192, 0, 2, 0), 24) || v4(ip, v4(192, 168, 0, 0), 16)
				|| v4(ip, v4(198, 18, 0, 0), 15) || v4(ip, v4(198, 51, 100, 0), 24) || v4(ip, v4(203, 0, 113, 0), 24)
				|| v4(ip, v4(240, 0, 0, 0), 4) || ip == -1;
		return privado || v4(ip, v4(224, 0, 0, 0), 4) || v4(ip, v4(100, 64, 0, 0), 10);
	}

	/** Os primeiros {@code bits} bits do endereço batem com os de {@code rede} (dado em hextetos de 16 bits)? */
	private static boolean v6(byte[] ip, int bits, int... rede) {
		for (int i = 0; i < bits; i++) {
			int hexteto = i / 16;
			int esperado = hexteto < rede.length ? rede[hexteto] : 0;
			int bitDoIp = (ip[i / 8] >> (7 - i % 8)) & 1;
			int bitEsperado = (esperado >> (15 - i % 16)) & 1;
			if (bitDoIp != bitEsperado) {
				return false;
			}
		}
		return true;
	}

	private static boolean internoV6(byte[] ip) {
		// 6to4, NAT64 e site-local embrulham ou apontam para a rede interna
		if (v6(ip, 16, 0x2002) || v6(ip, 96, 0x64, 0xff9b) || v6(ip, 48, 0x64, 0xff9b, 1) || v6(ip, 10, 0xfec0)) {
			return true;
		}
		boolean privado = v6(ip, 128) || v6(ip, 128, 0, 0, 0, 0, 0, 0, 0, 1) || v6(ip, 96, 0, 0, 0, 0, 0, 0xffff) || v6(ip, 64, 0x100) || v6(ip, 7, 0xfc00) || v6(ip, 10, 0xfe80)
				|| v6(ip, 20, 0x3fff) || v6(ip, 32, 0x2001, 0xdb8)
				|| (v6(ip, 23, 0x2001) && !excecaoDoPrivado(ip));
		return privado || v6(ip, 8, 0xff00) || reservado(ip);
	}

	private static boolean excecaoDoPrivado(byte[] ip) {
		return v6(ip, 128, 0x2001, 1, 0, 0, 0, 0, 0, 1) || v6(ip, 128, 0x2001, 1, 0, 0, 0, 0, 0, 2) || v6(ip, 32, 0x2001, 3)
				|| v6(ip, 48, 0x2001, 4, 0x112) || v6(ip, 28, 0x2001, 0x20) || v6(ip, 28, 0x2001, 0x30);
	}

	private static boolean reservado(byte[] ip) {
		return v6(ip, 8) || v6(ip, 8, 0x100) || v6(ip, 7, 0x200) || v6(ip, 6, 0x400) || v6(ip, 5, 0x800)
				|| v6(ip, 4, 0x1000) || v6(ip, 3, 0x4000) || v6(ip, 3, 0x6000) || v6(ip, 3, 0x8000) || v6(ip, 3, 0xa000)
				|| v6(ip, 3, 0xc000) || v6(ip, 4, 0xe000) || v6(ip, 5, 0xf000) || v6(ip, 6, 0xf800) || v6(ip, 9, 0xfe00);
	}
}
