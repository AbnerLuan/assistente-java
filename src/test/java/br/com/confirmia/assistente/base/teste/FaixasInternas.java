package br.com.confirmia.assistente.base.teste;

import java.util.List;
import java.util.Map;

/** As URLs de teste da spec 05 (D7): o que é interno e o que passa, só com IPs sintéticos e o DNS simulado por tabela. */
public final class FaixasInternas {

	private FaixasInternas() {
	}

	public static final String MSG_INTERNO = "Endereço da rede interna bloqueado. Peça ao administrador para liberar neste serviço";
	public static final String MSG_NAO_RESOLVE = "O endereço do serviço não foi encontrado";
	public static final String MSG_URL = "Endereço do serviço inválido";
	public static final String PUBLICO = "93.184.216.34";
	private static final String ARROBA = String.valueOf('@');

	/**
	 * URLs cujo host (literal ou numérico) é interno. Inclui as faixas de documentação (192.0.2.0/24, 198.51.100.0/24,
	 * 203.0.113.0/24, 2001:db8::/32): o {@code is_private} do Python as trata como privadas, então NÃO servem de IP público.
	 */
	public static final List<String> URLS = List.of(
			"http://127.0.0.1/hook", "http://127.255.255.254/hook", "http://10.0.0.5/hook", "http://172.16.0.5/hook",
			"http://172.31.255.255/hook", "http://192.168.1.10/hook", "http://169.254.169.254/latest/meta-data/",
			"http://100.64.0.1/hook", "http://100.127.255.254/hook", "http://[::1]/hook", "http://[fc00::1]/hook",
			"http://[fd12:3456::1]/hook", "http://[fe80::1]/hook", "http://[::ffff:127.0.0.1]/hook",
			"http://0.0.0.0/hook", "http://[::]/hook", "http://224.0.0.1/hook", "http://255.255.255.255/hook",
			"http://240.0.0.1/hook", "https://127.0.0.1/hook", "http://127.0.0.1:8080/hook", "http://[::1]:8080/hook",
			"http://u:p" + ARROBA + "127.0.0.1/hook",
			// formas de escrever o loopback que a resolução do sistema entende
			"http://2130706433/hook", "http://0x7f000001/hook", "http://0x7f.1/hook", "http://0177.0.0.1/hook",
			"http://127.1/hook", "http://[::ffff:7f00:1]/hook", "http://[64:ff9b::7f00:1]/hook",
			"http://[64:ff9b::a00:1]/hook", "http://[2002:7f00:1::]/hook", "http://[2002:a9fe:a9fe::]/hook",
			"http://[64:ff9b:1::7f00:1]/hook", "http://[::127.0.0.1]/hook", "http://[fe80::1%25eth0]/hook",
			"http://[fe80::1%eth0]/hook", "http://[fec0::1]/hook", "http://[::ffff:10.0.0.1]/hook",
			// documentação, benchmark e protocolo: privadas no Python
			"http://192.0.2.1/hook", "http://198.51.100.7/hook", "http://203.0.113.9/hook", "http://198.18.5.5/hook",
			"http://192.0.0.5/hook", "http://[2001:db8::1]/hook");

	/** Nomes que, no DNS simulado, resolvem para endereço interno. */
	public static final Map<String, List<String>> NOMES_INTERNOS = Map.of(
			"localhost", List.of("127.0.0.1", "::1"),
			"localhost.", List.of("::1"),
			"interno.exemplo.test", List.of("10.1.2.3"),
			"metadata.exemplo.test", List.of("169.254.169.254"),
			"rebind.exemplo.test", List.of("192.168.0.9"),
			"mapeado.exemplo.test", List.of("::ffff:10.0.0.1"),
			"cgnat.exemplo.test", List.of("100.100.100.100"),
			"nat64.exemplo.test", List.of("64:ff9b::a00:1"));

	/** IPs públicos, vizinhos das faixas internas (devem passar). */
	public static final List<String> PUBLICOS = List.of("8.8.8.8", "1.1.1.1", "93.184.216.34", "2606:4700:4700::1111",
			"2a00:1450:4001:81b::200e", "172.32.0.1", "172.15.255.255", "100.63.255.255", "100.128.0.1", "169.253.0.1",
			"169.255.0.1", "11.0.0.1", "9.255.255.255", "192.167.255.255", "192.169.0.1", "198.17.255.255",
			"198.20.0.1", "203.0.112.255", "203.0.114.1", "126.255.255.255", "128.0.0.1", "223.255.255.254",
			"::ffff:8.8.8.8");
}
