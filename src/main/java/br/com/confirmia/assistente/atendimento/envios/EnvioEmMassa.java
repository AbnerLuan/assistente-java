package br.com.confirmia.assistente.atendimento.envios;

import java.math.BigInteger;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.cliente.LinhaSemCliente;
import br.com.confirmia.assistente.atendimento.EnvioNaConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.limites.PortaoDosLimites;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.atendimento.memoria.NomeNoTexto;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;

/**
 * O envio em massa (envio_massa.py, spec 26 do Python): o mesmo texto a uma lista de telefones, um de cada vez, com intervalo aleatório e só
 * dentro de uma janela. Aqui ficam a validação, criar, ler, pausar, retomar e cancelar; o trabalhador que envia é o
 * {@link TrabalhadorDoEnvioEmMassa}. Todo o estado está no banco. Cada trecho que no Python não tem {@code await} (e portanto é atômico) é
 * uma transação aqui (D6). O texto do lote e os telefones nunca vão para o log.
 */
@Component
@NoPerfilAtendimento
public class EnvioEmMassa {

	private static final Logger log = LoggerFactory.getLogger(EnvioEmMassa.class);

	static final int INTERVALO_MIN_PADRAO = 30;
	static final int INTERVALO_MAX_PADRAO = 200;
	static final int INTERVALO_MIN_LIMITE = 30;
	static final int INTERVALO_MAX_LIMITE = 3600;
	static final int INTERVALO_FOLGA = 10;
	static final String JANELA_ABRE_A_PARTIR_DE = "06:00";
	static final String JANELA_FECHA_ATE = "22:00";
	static final int JANELA_MIN_MINUTOS = 60;
	static final int MAX_DESTINATARIOS = 500;
	static final int MAX_POR_NUMERO_POR_DIA = 500;
	static final int MAX_VALORES_RECEBIDOS = 2000;
	static final int MAX_TAMANHO_DO_VALOR = 40;
	static final int MAX_NOME = 100;
	private static final Pattern HORA = Pattern.compile("([01][0-9]|2[0-3]):([0-5][0-9])");

	public record Invalido(String valor, String motivo) {
	}

	public record Normalizado(List<String> validos, List<Invalido> invalidos, List<String> duplicados, List<String> doBot) {
	}

	/** O lote criado, ou o que já existia com a mesma chave ({@code novo} falso). */
	public record Criado(long id, boolean novo) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final TransactionTemplate transacao;
	private final RepositorioDeNumeros numeros;
	private final TelefonesDoEnvio telefones;
	private final Sorteio sorteio;
	private @Nullable PortaoDosLimites limites;
	private @Nullable NomeNoTexto nomes;

	EnvioEmMassa(JdbcClient jdbc, Clock relogio, TransactionTemplate transacao, RepositorioDeNumeros numeros,
			TelefonesDoEnvio telefones, Sorteio sorteio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
		this.transacao = transacao;
		this.numeros = numeros;
		this.telefones = telefones;
		this.sorteio = sorteio;
	}

	/**
	 * Por método, e não no construtor: a assinatura do construtor está no store congelado do ArchUnit (a linha de base não cresce). Os limites do
	 * cliente (spec F3, F3b) são lidos do banco a cada lote devido.
	 */
	@Autowired
	void limites(PortaoDosLimites limites) {
		this.limites = limites;
	}

	/** Spec M, M3: o texto do lote só aceita {nome} como variável de memória. Por método, como os limites (o construtor está no store do ArchUnit). */
	@Autowired
	void nomes(NomeNoTexto nomes) {
		this.nomes = nomes;
	}

	/** O texto do lote tem outra variável de memória além de {nome}? (Só com a chave da memória ligada.) */
	boolean temVariavelDeMemoria(String texto) {
		return nomes != null && nomes.temOutraVariavelDeMemoria(texto);
	}

	/** O cliente já reservou hoje o envio em massa do seu teto do dia (D14): o lote espera a próxima abertura da janela. Registra o aviso do dia. */
	boolean tetoDoClienteNoDia() {
		return Objects.requireNonNull(limites).envioEmMassaBloqueado();
	}

	/**
	 * O cliente chegou ao teto de mensagens por hora (D14): só o proativo espera, até a janela de uma hora abrir uma vaga (a resposta a quem escreveu
	 * sai sempre). {@code null} quando não há teto a respeitar.
	 */
	@Nullable
	LocalDateTime esperaPelasMensagensDaHora(LocalDateTime momento) {
		var portao = Objects.requireNonNull(limites);
		return portao.proativoBloqueado() ? portao.proativoLiberadoEm().orElse(momento.plusHours(1)).plusSeconds(1) : null;
	}

	<T> T emTransacao(Supplier<T> acao) {
		return transacao.execute(status -> acao.get());
	}

	// --- telefones ---

	/** O {@code str(valor)} do Python para o que não é texto (só os testes passam isso: o corpo do pedido só traz texto). */
	private static String comoTexto(Object valor) {
		if (valor == null) {
			return "None";
		}
		if (valor instanceof Boolean b) {
			return b ? "True" : "False";
		}
		return String.valueOf(valor);
	}

	private static String cortar(String texto, int pontos) {
		return texto.codePointCount(0, texto.length()) <= pontos ? texto : texto.substring(0, texto.offsetByCodePoints(0, pontos));
	}

	/** Valida e deduplica a lista, sem gravar nada (:111-135). */
	public Normalizado normalizar(List<?> valores) {
		Set<String> doBotTodos = telefones.telefonesDoBot();
		var validos = new ArrayList<String>();
		var vistos = new HashSet<String>();
		var invalidos = new ArrayList<Invalido>();
		var duplicados = new ArrayList<String>();
		var doBot = new ArrayList<String>();
		for (Object valor : valores) {
			if (valor instanceof String texto && PythonTexto.strip(texto).isEmpty()) {
				continue;
			}
			var um = TelefonesDoEnvio.umTelefone(valor);
			if (um.telefone() == null) {
				invalidos.add(new Invalido(cortar(comoTexto(valor), MAX_TAMANHO_DO_VALOR), Objects.requireNonNull(um.motivo(), "telefone sem motivo")));
			}
			else if (doBotTodos.contains(um.telefone())) {
				if (!doBot.contains(um.telefone())) {
					doBot.add(um.telefone());
				}
			}
			else if (vistos.contains(um.telefone())) {
				duplicados.add(um.telefone());
			}
			else {
				vistos.add(um.telefone());
				validos.add(um.telefone());
			}
		}
		return new Normalizado(validos, invalidos, duplicados, doBot);
	}

	/** O {@code round()} do Python (arredondamento bancário). */
	public static long duracaoEstimadaS(int quantidade, int intervaloMinS, int intervaloMaxS) {
		return (long) Math.rint(quantidade * ((double) intervaloMinS + intervaloMaxS) / 2);
	}

	// --- validação dos parâmetros ---

	static int minutos(Object hora) {
		var casou = hora instanceof String texto ? HORA.matcher(texto) : null;
		if (casou == null || !casou.matches()) {
			throw new ErroEnvio("janela_invalida", 422);
		}
		return Integer.parseInt(casou.group(1)) * 60 + Integer.parseInt(casou.group(2));
	}

	public static void validarJanela(Object inicio, Object fim) {
		int a = minutos(inicio);
		int b = minutos(fim);
		if (a < minutos(JANELA_ABRE_A_PARTIR_DE) || b > minutos(JANELA_FECHA_ATE) || b - a < JANELA_MIN_MINUTOS) {
			throw new ErroEnvio("janela_invalida", 422);
		}
	}

	private static BigInteger inteiro(Object valor) {
		return valor instanceof Integer || valor instanceof Long ? BigInteger.valueOf(((Number) valor).longValue())
				: valor instanceof BigInteger grande ? grande : null;
	}

	public static void validarIntervalo(Object minimo, Object maximo) {
		BigInteger a = inteiro(minimo);
		BigInteger b = inteiro(maximo);
		if (a == null || b == null || a.compareTo(BigInteger.valueOf(INTERVALO_MIN_LIMITE)) < 0
				|| b.compareTo(BigInteger.valueOf(INTERVALO_MAX_LIMITE)) > 0
				|| b.compareTo(a.add(BigInteger.valueOf(INTERVALO_FOLGA))) < 0) {
			throw new ErroEnvio("intervalo_invalido", 422);
		}
	}

	/** O número tem de existir, estar ativo e conectado. */
	public static void numeroEmCondicoes(Numero numero) {
		if (numero == null) {
			throw new ErroEnvio("numero_nao_encontrado", 404);
		}
		if (!numero.ativo() || !"conectado".equals(numero.status())) {
			throw new ErroEnvio("numero_indisponivel", 409);
		}
	}

	void numeroEmCondicoes(long numeroId) {
		numeroEmCondicoes(numeros.achar(numeroId).orElse(null));
	}

	// --- criar ---

	private static String nomeDoLote(String nome) {
		String limpo = cortar(nome == null ? "" : PythonTexto.strip(nome), MAX_NOME);
		return limpo.isEmpty() ? null : limpo;
	}

	/**
	 * Cria o lote com os telefones válidos; a mesma chave devolve o lote que já existe ({@code novo} falso). Da busca pela chave à
	 * inserção dos itens é uma transação só: duas requisições com a mesma chave dão um 201 e um 200 (D6).
	 */
	public Criado criar(Object chaveBruta, long numeroId, String nome, Object textoBruto, List<?> valores, Object intervaloMinS,
			Object intervaloMaxS, Object janelaInicio, Object janelaFim, Object aceite, Long usuarioId, String login) {
		String chave;
		String texto;
		try {
			chave = EnvioNaConversa.validarChave(chaveBruta);
			texto = EnvioNaConversa.validarTexto(textoBruto);
		}
		catch (IllegalArgumentException invalido) {
			throw new ErroEnvio(invalido.getMessage().contains("chave") ? "chave_invalida" : "texto_invalido", 422);
		}
		if (temVariavelDeMemoria(texto)) {
			throw new ErroEnvio("texto_invalido", 422);
		}
		if (!Boolean.TRUE.equals(aceite)) {
			throw new ErroEnvio("aceite_obrigatorio", 422);
		}
		validarIntervalo(intervaloMinS, intervaloMaxS);
		validarJanela(janelaInicio, janelaFim);
		int minimo = ((Number) intervaloMinS).intValue();
		String nomeFinal = nomeDoLote(nome);
		var resultado = emTransacao(() -> {
			var existente = jdbc.sql("SELECT id, numero_id, texto FROM atendimento_envio_lote WHERE chave = ?").param(chave).query().listOfRows();
			if (!existente.isEmpty()) {
				var linha = existente.getFirst();
				if (((Number) linha.get("numero_id")).longValue() != numeroId || !texto.equals(linha.get("texto"))) {
					throw new ErroEnvio("chave_reutilizada", 409);
				}
				return new Criado(((Number) linha.get("id")).longValue(), false);
			}
			Normalizado lista = normalizar(valores);
			if (lista.validos().isEmpty()) {
				throw new ErroEnvio("sem_destinatarios", 422);
			}
			if (lista.validos().size() > MAX_DESTINATARIOS) {
				throw new ErroEnvio("muitos_destinatarios", 422);
			}
			String momento = TempoDoEnvio.agora(relogio);
			numeroEmCondicoes(numeroId);
			if (jdbc.sql("SELECT 1 FROM atendimento_envio_lote WHERE numero_id = ? AND estado IN ('em_andamento','pausado')")
					.param(numeroId).query().listOfRows().size() > 0) {
				throw new ErroEnvio("lote_ativo_no_numero", 409);
			}
			String proximo = TempoDoEnvio.depois(relogio, sorteio.randint(0, minimo));
			long loteId = jdbc.sql("INSERT INTO atendimento_envio_lote (chave, numero_id, nome, texto, intervalo_min_s, intervalo_max_s, "
					+ "janela_inicio, janela_fim, estado, proximo_envio_em, usuario_id, login, aceite_em, criado_em, atualizado_em) "
					+ "VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'em_andamento', ?, ?, ?, ?, ?, ?) RETURNING id")
					.params(chave, numeroId, nomeFinal, texto, minimo, ((Number) intervaloMaxS).intValue(), janelaInicio, janelaFim,
							proximo, usuarioId, login, momento, momento, momento)
					.query(Long.class).single();
			int ordem = 0;
			for (String telefone : lista.validos()) {
				jdbc.sql("INSERT INTO atendimento_envio_item (lote_id, ordem, telefone, atualizado_em) VALUES (?, ?, ?, ?)")
						.params(loteId, ordem++, telefone, momento).update();
			}
			return new Criado(loteId, true);
		});
		if (resultado.novo()) {
			log.info("Envio em massa: lote {} criado com {} destinatário(s) no número {}", resultado.id(),
					totalDeItens(resultado.id()), numeroId);
		}
		return resultado;
	}

	private long totalDeItens(long loteId) {
		return jdbc.sql("SELECT count(*) FROM atendimento_envio_item WHERE lote_id = ?").param(loteId).query(Long.class).single();
	}

	// --- ler ---

	private Map<Long, Map<String, Object>> contagens(List<Long> loteIds) {
		var saida = new LinkedHashMap<Long, Map<String, Object>>();
		if (loteIds.isEmpty()) {
			return saida;
		}
		for (Long id : loteIds) {
			saida.put(id, new LinkedHashMap<>());
		}
		String marcas = String.join(",", java.util.Collections.nCopies(loteIds.size(), "?"));
		for (var linha : jdbc.sql("SELECT lote_id, estado, count(*) AS n FROM atendimento_envio_item WHERE lote_id IN (" + marcas
				+ ") GROUP BY lote_id, estado ORDER BY lote_id, estado").params(loteIds.toArray()).query().listOfRows()) {
			saida.get(((Number) linha.get("lote_id")).longValue()).put((String) linha.get("estado"), ((Number) linha.get("n")).longValue());
		}
		return saida;
	}

	private static Map<String, Object> saida(Map<String, Object> lote, Map<String, Object> contagens) {
		var m = new LinkedHashMap<String, Object>();
		for (String campo : List.of("id", "numero_id")) {
			m.put(campo, lote.get(campo));
		}
		m.put("numero_apelido", lote.get("numero_apelido"));
		for (String campo : List.of("nome", "estado", "pausa_motivo", "proximo_envio_em", "intervalo_min_s", "intervalo_max_s",
				"janela_inicio", "janela_fim", "falhas_seguidas", "login", "criado_em", "encerrado_em")) {
			m.put(campo, lote.get(campo));
		}
		m.put("total", contagens.values().stream().mapToLong(v -> ((Number) v).longValue()).sum());
		m.put("contagens", contagens);
		return m;
	}

	private static final String LOTE_COM_APELIDO = "SELECT l.*, n.apelido AS numero_apelido FROM atendimento_envio_lote l "
			+ "JOIN numero n ON n.id = l.numero_id ";

	public List<Map<String, Object>> listar(Long numeroId, String estado, int limite) {
		var filtros = new ArrayList<String>();
		var params = new ArrayList<Object>();
		if (numeroId != null) {
			filtros.add("l.numero_id = ?");
			params.add(numeroId);
		}
		if (estado != null) {
			filtros.add("l.estado = ?");
			params.add(estado);
		}
		String onde = filtros.isEmpty() ? "" : "WHERE " + String.join(" AND ", filtros) + " ";
		params.add(limite);
		var lotes = jdbc.sql(LOTE_COM_APELIDO + onde + "ORDER BY l.id DESC LIMIT ?").params(params.toArray()).query(LinhaSemCliente::comoListOfRows).list();
		var contagens = contagens(lotes.stream().map(x -> ((Number) x.get("id")).longValue()).toList());
		var saida = new ArrayList<Map<String, Object>>();
		for (var lote : lotes) {
			saida.add(saida(lote, contagens.get(((Number) lote.get("id")).longValue())));
		}
		return saida;
	}

	/** O lote com o texto e uma página de itens; null se o lote não existe. */
	public Map<String, Object> detalhe(long loteId, int limite, long depoisDe) {
		var lotes = jdbc.sql(LOTE_COM_APELIDO + "WHERE l.id = ?").param(loteId).query(LinhaSemCliente::comoListOfRows).list();
		if (lotes.isEmpty()) {
			return null;
		}
		var lote = lotes.getFirst();
		var itens = jdbc.sql("SELECT ordem, telefone, estado, motivo, tentativas, conversa_id, enviado_em FROM atendimento_envio_item "
				+ "WHERE lote_id = ? AND ordem > ? ORDER BY ordem LIMIT ?").params(loteId, depoisDe, limite).query().listOfRows();
		var m = saida(lote, contagens(List.of(loteId)).get(loteId));
		m.put("texto", lote.get("texto"));
		m.put("itens", itens);
		m.put("proxima_pagina", itens.size() == limite ? itens.getLast().get("ordem") : null);
		return m;
	}

	// --- pausar, retomar, cancelar ---

	private Map<String, Object> ativo(long loteId) {
		var lotes = jdbc.sql("SELECT * FROM atendimento_envio_lote WHERE id = ?").param(loteId).query(LinhaSemCliente::comoListOfRows).list();
		if (lotes.isEmpty()) {
			throw new ErroEnvio("lote_nao_encontrado", 404);
		}
		return lotes.getFirst();
	}

	public void pausar(long loteId) {
		emTransacao(() -> {
			var lote = ativo(loteId);
			if (!"em_andamento".equals(lote.get("estado"))) {
				throw new ErroEnvio("transicao_invalida", 409);
			}
			jdbc.sql("UPDATE atendimento_envio_lote SET estado = 'pausado', pausa_motivo = 'manual', atualizado_em = ? "
					+ "WHERE id = ? AND estado = 'em_andamento'").params(TempoDoEnvio.agora(relogio), loteId).update();
			return null;
		});
	}

	/** Nunca antes do que já estava marcado: pausar e retomar não encurta o intervalo desde o último envio. */
	public void retomar(long loteId) {
		emTransacao(() -> {
			var lote = ativo(loteId);
			if (!"pausado".equals(lote.get("estado"))) {
				throw new ErroEnvio("transicao_invalida", 409);
			}
			numeroEmCondicoes(((Number) lote.get("numero_id")).longValue());
			String novo = TempoDoEnvio.depois(relogio, sorteio.randint(0, ((Number) lote.get("intervalo_min_s")).intValue()));
			String marcado = (String) lote.get("proximo_envio_em");
			String proximo = marcado != null && marcado.compareTo(novo) > 0 ? marcado : novo;
			jdbc.sql("UPDATE atendimento_envio_lote SET estado = 'em_andamento', pausa_motivo = NULL, falhas_seguidas = 0, "
					+ "proximo_envio_em = ?, atualizado_em = ? WHERE id = ? AND estado = 'pausado'")
					.params(proximo, TempoDoEnvio.agora(relogio), loteId).update();
			return null;
		});
	}

	/** Marca os pendentes como cancelados; o item que está enviando termina. */
	public void cancelar(long loteId) {
		emTransacao(() -> {
			var lote = ativo(loteId);
			if (!"em_andamento".equals(lote.get("estado")) && !"pausado".equals(lote.get("estado"))) {
				throw new ErroEnvio("transicao_invalida", 409);
			}
			String momento = TempoDoEnvio.agora(relogio);
			jdbc.sql("UPDATE atendimento_envio_item SET estado = 'cancelado', motivo = 'cancelado', atualizado_em = ? "
					+ "WHERE lote_id = ? AND estado = 'pendente'").params(momento, loteId).update();
			jdbc.sql("UPDATE atendimento_envio_lote SET estado = 'cancelado', encerrado_em = ?, proximo_envio_em = NULL, "
					+ "atualizado_em = ? WHERE id = ?").params(momento, momento, loteId).update();
			return null;
		});
	}

	/** Envios do número no dia local, somando os lotes (o que já saiu, ficou incerto ou está saindo). */
	public int enviadosHoje(long numeroId) {
		LocalDate hoje = LocalDate.now(relogio);
		return jdbc.sql("SELECT count(*) FROM atendimento_envio_item i JOIN atendimento_envio_lote l ON l.id = i.lote_id "
				+ "WHERE l.numero_id = ? AND i.estado IN ('enviando','enviado','incerto') AND i.reservado_em >= ? AND i.reservado_em < ?")
				.params(numeroId, hoje.toString(), hoje.plusDays(1).toString()).query(Integer.class).single();
	}

	static boolean naJanela(LoteDoEnvio lote, LocalDateTime momento) {
		int agora = momento.getHour() * 60 + momento.getMinute();
		return EnvioEmMassa.minutos(lote.janelaInicio()) <= agora && agora < EnvioEmMassa.minutos(lote.janelaFim());
	}

	/** A próxima abertura: hoje, se a janela ainda não abriu; senão amanhã. */
	static LocalDateTime proximaAbertura(LoteDoEnvio lote, LocalDateTime momento) {
		int minutos = EnvioEmMassa.minutos(lote.janelaInicio());
		LocalTime inicio = LocalTime.of(minutos / 60, minutos % 60);
		var dia = momento.toLocalTime().isBefore(inicio) ? momento.toLocalDate() : momento.toLocalDate().plusDays(1);
		return LocalDateTime.of(dia, inicio);
	}

	/** Só o tipo e a pilha: a mensagem de uma exceção pode trazer o texto do lote, o telefone ou o token. */
	static Throwable semMensagem(Throwable falha) {
		var limpa = new RuntimeException(falha.getClass().getName());
		limpa.setStackTrace(falha.getStackTrace());
		return limpa;
	}
}
