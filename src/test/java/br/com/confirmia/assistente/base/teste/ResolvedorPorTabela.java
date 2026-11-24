package br.com.confirmia.assistente.base.teste;

import java.net.UnknownHostException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import br.com.confirmia.assistente.base.rede.ResolvedorDeNomes;

/**
 * O {@link ResolvedorDeNomes} dos testes (D7 da spec 05): resolve por tabela, nunca pela rede. Como o {@code dns_falso}
 * do conftest do Python: o que está na tabela vale; um literal de IP (inclusive as formas decimal, hexa, octal e
 * abreviada do {@code inet_aton}: 2130706433, 0x7f.1, 0177.0.0.1, 127.1) volta como o IP; qualquer outro nome vira um IP
 * público ({@link #PUBLICO}). Registra cada chamada (host e porta), na ordem.
 */
public final class ResolvedorPorTabela implements ResolvedorDeNomes {

	/** IP público do exemplo clássico do Python (example.com). Não é de faixa de documentação (essas são internas). */
	public static final String PUBLICO = "93.184.216.34";

	public record Chamada(String host, int porta) {
	}

	private final Map<String, Object> tabela = new ConcurrentHashMap<>();
	private final List<Chamada> chamadas = new CopyOnWriteArrayList<>();

	public ResolvedorPorTabela mapear(String host, String... ips) {
		tabela.put(host, List.of(ips));
		return this;
	}

	/** O host não resolve (o getaddrinfo do Python levanta gaierror). */
	public ResolvedorPorTabela naoResolve(String host) {
		tabela.put(host, new UnknownHostException(host));
		return this;
	}

	public ResolvedorPorTabela levanta(String host, Exception erro) {
		tabela.put(host, erro);
		return this;
	}

	public void zerar() {
		tabela.clear();
		chamadas.clear();
	}

	public List<Chamada> chamadas() {
		return List.copyOf(chamadas);
	}

	@Override
	@SuppressWarnings("unchecked")
	public List<String> resolver(String host, int porta) throws Exception {
		chamadas.add(new Chamada(host, porta));
		Object entrada = tabela.get(host);
		if (entrada instanceof Exception erro) {
			throw erro;
		}
		if (entrada instanceof List<?> ips) {
			return (List<String>) ips;
		}
		if (host.contains(":")) {
			return List.of(host); // literal IPv6 (com ou sem escopo)
		}
		String ipv4 = inetAton(host);
		return List.of(ipv4 != null ? ipv4 : PUBLICO);
	}

	/** O {@code inet_aton} do sistema: de 1 a 4 partes, cada uma em decimal, octal (0...) ou hexa (0x...). */
	static String inetAton(String texto) {
		String[] partes = texto.split("\\.", -1);
		if (partes.length < 1 || partes.length > 4) {
			return null;
		}
		long[] n = new long[partes.length];
		try {
			for (int i = 0; i < partes.length; i++) {
				String p = partes[i];
				if (p.isEmpty()) {
					return null;
				}
				if (p.startsWith("0x") || p.startsWith("0X")) {
					n[i] = Long.parseLong(p.substring(2), 16);
				}
				else if (p.length() > 1 && p.startsWith("0")) {
					n[i] = Long.parseLong(p.substring(1), 8);
				}
				else {
					n[i] = Long.parseLong(p);
				}
			}
		}
		catch (NumberFormatException erro) {
			return null;
		}
		long valor = 0;
		for (int i = 0; i < n.length - 1; i++) {
			if (n[i] > 255) {
				return null;
			}
			valor |= n[i] << (24 - 8 * i);
		}
		long ultimo = n[n.length - 1];
		long limite = 1L << (8 * (5 - n.length));
		if (ultimo >= limite) {
			return null;
		}
		valor |= ultimo;
		return ((valor >> 24) & 255) + "." + ((valor >> 16) & 255) + "." + ((valor >> 8) & 255) + "." + (valor & 255);
	}
}
