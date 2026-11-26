package br.com.confirmia.assistente.atendimento;

import java.time.Duration;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.concorrencia.ConversaOcupada;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.canal.Envio;
import br.com.confirmia.assistente.canal.NumeroDoCanal;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;

/**
 * Enviar um texto numa conversa do atendimento, pelo número dela, como se o colaborador o digitasse no celular: é regra do
 * atendimento (o painel e o envio em massa a usam), não da tela. Ordem (garantias 8 e 9): confere a conversa e o número, lock da
 * conversa (espera máxima), reserva opcional, trava de envio do destino, canal (que grava {@code mensagem_enviada}), registro
 * ainda sob o lock, solta o lock. Também guarda os validadores do texto e da chave e o código de recusa com o status HTTP.
 */
@Component
@NoPerfilAtendimento
public class EnvioNaConversa {

	// O nome do logger é o da classe de onde o código saiu (a linha de log não muda)
	private static final Logger log = LoggerFactory.getLogger("br.com.confirmia.assistente.atendimento.painel.EnvioPeloPainel");

	static final int LIMITE_TEXTO = 10000;
	private static final Pattern UUID_V4 = Pattern
			.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}");

	/** Código da recusa -> status HTTP (a rota traduz; o corpo nunca leva o texto). */
	public static final Map<String, Integer> STATUS = Map.of("conversa_ocupada", 409, "em_andamento", 409, "chave_reutilizada", 409,
			"numero_indisponivel", 409, "conversa_nao_autorizada", 409, "limite", 429, "nao_enviada", 502);

	public static class Recusa extends RuntimeException {

		private final String codigo;

		public Recusa(String codigo) {
			super(codigo);
			this.codigo = codigo;
		}

		public String codigo() {
			return codigo;
		}
	}

	private final JdbcClient jdbc;
	private final LocksDeConversa locks;
	private final TravasDeEnvio travas;
	private final Canais canais;
	private final RepositorioDeNumeros numeros;

	EnvioNaConversa(JdbcClient jdbc, LocksDeConversa locks, TravasDeEnvio travas, Canais canais, RepositorioDeNumeros numeros) {
		this.jdbc = jdbc;
		this.locks = locks;
		this.travas = travas;
		this.canais = canais;
		this.numeros = numeros;
	}

	// --- validação (estática, sem Spring) ---

	/** {@code validar_texto}: o texto sem as pontas, de 1 a 10.000 pontos de código, sem surrogate nem controle (menos \n e \t). */
	public static String validarTexto(Object bruto) {
		String texto = bruto instanceof String s ? PythonTexto.strip(s) : "";
		if (texto.isEmpty()) {
			throw new IllegalArgumentException("escreva a mensagem");
		}
		if (texto.codePointCount(0, texto.length()) > LIMITE_TEXTO) {
			throw new IllegalArgumentException("a mensagem passa de " + LIMITE_TEXTO + " caracteres");
		}
		for (int i = 0; i < texto.length();) {
			int c = texto.codePointAt(i);
			i += Character.charCount(c);
			int tipo = Character.getType(c);
			if (tipo == Character.SURROGATE) {
				throw new IllegalArgumentException("texto com caractere inválido (surrogate)");
			}
			if (tipo == Character.CONTROL && c != '\n' && c != '\t') {
				throw new IllegalArgumentException("texto com caractere de controle");
			}
		}
		return texto;
	}

	/** {@code validar_chave}: um UUID v4 canônico (maiúscula é aceita e volta em minúscula). */
	public static String validarChave(Object bruta) {
		if (!(bruta instanceof String chave) || !UUID_V4.matcher(chave).matches()) {
			throw new IllegalArgumentException("chave inválida: use um UUID v4");
		}
		return chave.toLowerCase(java.util.Locale.ROOT);
	}

	// --- conferência ---

	private record Conferida(ConversaDoModulo conversa, Numero numero) {
	}

	/** Conversa e número lidos agora (decisão 7 da spec do Python). */
	private Conferida conferir(long conversaId) {
		record Linha(long id, long numeroId, String jid, String apelido, boolean autorizada, String tipoJid, String destinoTipo,
				String destinoModulo) {
		}
		Linha c = jdbc.sql("SELECT id, numero_id, jid, apelido, autorizada, tipo_jid, destino_tipo, destino_modulo FROM conversa "
				+ "WHERE id = ?").param(conversaId)
				.query((rs, i) -> new Linha(rs.getLong("id"), rs.getLong("numero_id"), rs.getString("jid"), rs.getString("apelido"),
						rs.getBoolean("autorizada"), rs.getString("tipo_jid"), rs.getString("destino_tipo"), rs.getString("destino_modulo")))
				.optional().orElse(null);
		if (c == null || !"individual".equals(c.tipoJid()) || !c.autorizada() || !"MODULO".equals(c.destinoTipo())
				|| !EstadoDaConversa.NOME.equals(c.destinoModulo())) {
			throw new Recusa("conversa_nao_autorizada");
		}
		Numero numero = numeros.achar(c.numeroId()).orElse(null);
		if (numero == null || !numero.ativo() || "desconectado".equals(numero.status())) {
			throw new Recusa("numero_indisponivel");
		}
		return new Conferida(new ConversaDoModulo(c.id(), c.numeroId(), c.jid(), c.apelido(), true, c.destinoTipo(),
				c.destinoModulo()), numero);
	}

	/**
	 * O mesmo envio, pelo id da conversa: lê a conversa e o número agora (como a recusa rápida de {@link #enviarNaConversa(ConversaDoModulo, Numero,
	 * String, Function, Duration, Runnable)}) e a retomada (VR) não precisa conhecer o tipo do número.
	 */
	public Envio enviarNaConversa(long conversaId, String texto, Function<String, Long> registrar, Duration prazo, @Nullable Runnable reservar) {
		Conferida atual = conferir(conversaId);
		return enviarNaConversa(atual.conversa(), atual.numero(), texto, registrar, prazo, reservar);
	}

	/**
	 * Confere o número, segura o lock da conversa e a trava de envio, envia pelo canal do número e, com ok, chama
	 * {@code registrar(waMsgId)} ainda sob o lock. {@code reservar} (opcional) roda sob o lock, antes da trava de envio e do
	 * POST. Levanta {@link Recusa} ({@code conversa_ocupada} se o lock não veio no prazo; os demais códigos de {@link #STATUS}).
	 */
	public Envio enviarNaConversa(ConversaDoModulo conversa, Numero numero, String texto, Function<String, Long> registrar,
			Duration prazo, @Nullable Runnable reservar) {
		// Sem lock: recusa logo o que já se sabe errado
		conferir(conversa.id());
		try {
			return locks.comLock(numero.id(), conversa.jid(), prazo, () -> {
				Conferida atual = conferir(conversa.id());
				if (reservar != null) {
					reservar.run();
				}
				return travas.comTrava(atual.conversa().jid(), atual.numero().id(), texto, () -> {
					Envio envio = canais.doNumero(doCanal(atual.numero()))
							.enviarTexto(atual.conversa().jid(), texto, atual.conversa().id());
					if (envio.ok()) {
						try {
							registrar.apply(envio.waMsgId());
						}
						catch (Exception falha) {
							// A mensagem saiu e o eco dela já está coberto por mensagem_enviada
							log.error("Atendimento: falha ao registrar o envio pelo painel na conversa {}", atual.conversa().id(),
									falha);
						}
					}
					return envio;
				});
			});
		}
		catch (ConversaOcupada ocupada) {
			throw new Recusa("conversa_ocupada");
		}
	}

	private static NumeroDoCanal doCanal(Numero n) {
		return new NumeroDoCanal(n.id(), n.instancia(), n.telefone(), n.botLid(), n.ativo(), n.status());
	}
}
