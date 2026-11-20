package br.com.confirmia.assistente.nucleo;

import java.net.InetAddress;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.stereotype.Component;

/**
 * Recusa que um serviço aponte para endereço interno (rede_segura.py, spec 41 do Python): resolve o host e recusa se
 * QUALQUER IP resolvido for interno (loopback, privado, link-local, multicast, reservado, CGNAT, NAT64, 6to4, site-local).
 * Com {@code permiteInterno} só a URL malformada e o host que não resolve são recusados. Não protege contra DNS rebinding
 * entre a checagem e a conexão, como o Python.
 */
@Component
public class RedeSegura {

	public static final Duration TIMEOUT_DNS = Duration.ofSeconds(5);
	private static final ExecutorService DNS = Executors.newVirtualThreadPerTaskExecutor();

	public enum Motivo {
		REDE_INTERNA("Endereço da rede interna bloqueado. Peça ao administrador para liberar neste serviço"),
		HOST_NAO_RESOLVE("O endereço do serviço não foi encontrado"),
		URL_INVALIDA("Endereço do serviço inválido");

		private final String mensagem;

		Motivo(String mensagem) {
			this.mensagem = mensagem;
		}

		public String mensagem() {
			return mensagem;
		}
	}

	private final ResolvedorDeNomes resolvedor;

	public RedeSegura(ResolvedorDeNomes resolvedor) {
		this.resolvedor = resolvedor;
	}

	/** Vazio se pode chamar; senão o motivo da recusa. */
	public Optional<Motivo> conferirUrl(String url, boolean permiteInterno) {
		String host;
		int porta;
		try {
			var partes = UrlDoPython.dividir(url);
			host = partes.host();
			porta = partes.porta() != 0 ? partes.porta() : "https".equals(partes.esquema()) ? 443 : 80;
		}
		catch (IllegalArgumentException malformada) {
			return Optional.of(Motivo.URL_INVALIDA);
		}
		if (host == null) {
			return Optional.of(Motivo.URL_INVALIDA);
		}
		List<String> ips;
		try {
			ips = resolver(host, porta);
		}
		catch (Exception falha) {
			return Optional.of(Motivo.HOST_NAO_RESOLVE);
		}
		if (ips == null || ips.isEmpty()) {
			return Optional.of(Motivo.HOST_NAO_RESOLVE);
		}
		if (permiteInterno) {
			return Optional.empty();
		}
		for (String ip : ips) {
			byte[] bytes = bytesDoIp(ip);
			if (bytes == null) {
				return Optional.of(Motivo.HOST_NAO_RESOLVE);
			}
			if (FaixasDeIp.interno(bytes)) {
				return Optional.of(Motivo.REDE_INTERNA);
			}
		}
		return Optional.empty();
	}

	/**
	 * A conferência do pedido de verdade: além de {@link #conferirUrl}, o endereço que o cliente HTTP vai usar (o parser do
	 * Java) tem de ser o mesmo que foi conferido (o do Python). Userinfo e '@' extras, barra invertida e afins fazem os dois
	 * parsers verem hosts diferentes (SSRF por diferença de parser): host ou porta que divergem, ou URL que o Java não lê,
	 * são URL_INVALIDA. Com {@code permiteInterno} nada disso é necessário (nenhum endereço é recusado).
	 */
	public Optional<Motivo> conferirPedido(String url, boolean permiteInterno) {
		var recusa = conferirUrl(url, permiteInterno);
		if (recusa.isPresent() || permiteInterno) {
			return recusa;
		}
		try {
			var conferida = UrlDoPython.dividir(url);
			java.net.URI uri = java.net.URI.create(url);
			String hostDoPedido = uri.getHost() == null ? null
					: uri.getHost().replace("[", "").replace("]", "").toLowerCase(Locale.ROOT);
			String esquema = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
			int portaDoPedido = uri.getPort() > 0 ? uri.getPort() : "https".equals(esquema) ? 443 : 80;
			int portaConferida = conferida.porta() != 0 ? conferida.porta() : "https".equals(conferida.esquema()) ? 443 : 80;
			if (hostDoPedido == null || !hostDoPedido.equals(conferida.host()) || portaDoPedido != portaConferida) {
				return Optional.of(Motivo.URL_INVALIDA);
			}
			return Optional.empty();
		}
		catch (IllegalArgumentException naoLe) {
			return Optional.of(Motivo.URL_INVALIDA);
		}
	}

	private List<String> resolver(String host, int porta) throws Exception {
		var tarefa = DNS.submit(() -> resolvedor.resolver(host, porta));
		try {
			return tarefa.get(TIMEOUT_DNS.toMillis(), TimeUnit.MILLISECONDS);
		}
		catch (TimeoutException estourou) {
			tarefa.cancel(true);
			throw estourou;
		}
		catch (InterruptedException interrompida) {
			tarefa.cancel(true);
			Thread.currentThread().interrupt();
			throw interrompida;
		}
		catch (ExecutionException falha) {
			throw falha;
		}
	}

	/** O {@code ipaddress.ip_address} do Python (escopo de IPv6 cortado); null se não for IP. IPv6 mapeado volta com 4 bytes. */
	static byte[] bytesDoIp(String texto) {
		String ip = texto.split("%", 2)[0];
		if (ip.indexOf(':') < 0) {
			return ipv4(ip);
		}
		for (int i = 0; i < ip.length(); i++) {
			char c = ip.charAt(i);
			if (!(c == ':' || c == '.' || Character.digit(c, 16) >= 0 && c < 128)) {
				return null;
			}
		}
		try {
			// Só dígitos hexa, ':' e '.', com ':' presente: literal IPv6, nunca consulta DNS
			return InetAddress.getByName(ip.toLowerCase(Locale.ROOT)).getAddress();
		}
		catch (Exception invalido) {
			return null;
		}
	}

	private static byte[] ipv4(String ip) {
		String[] partes = ip.split("\\.", -1);
		if (partes.length != 4) {
			return null;
		}
		byte[] bytes = new byte[4];
		for (int i = 0; i < 4; i++) {
			String p = partes[i];
			if (p.isEmpty() || p.length() > 3 || (p.length() > 1 && p.charAt(0) == '0')) {
				return null;
			}
			int valor = 0;
			for (int k = 0; k < p.length(); k++) {
				char c = p.charAt(k);
				if (c < '0' || c > '9') {
					return null;
				}
				valor = valor * 10 + (c - '0');
			}
			if (valor > 255) {
				return null;
			}
			bytes[i] = (byte) valor;
		}
		return bytes;
	}
}
