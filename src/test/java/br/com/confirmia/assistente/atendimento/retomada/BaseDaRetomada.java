package br.com.confirmia.assistente.atendimento.retomada;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.atendimento.BaseDaNuvem;
import br.com.confirmia.assistente.atendimento.envios.BaseDoEnvioEmMassa;
import br.com.confirmia.assistente.atendimento.envios.SorteioDeTeste;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import tools.jackson.databind.JsonNode;

/**
 * Base dos testes da fatia VR (retomada configurável). Sem rede nem WhatsApp: a Evolution é a falsa do loopback, o tempo anda só pelo
 * {@code RelogioDeTeste} (o laço é chamado à mão com {@code laco.voltar()}, nunca roda sozinho) e o sorteio de 45 a 180 s é o {@link SorteioDeTeste}.
 * O cenário padrão é o da spec: retomada {@code [1, 3, 7]} dias, janela 09:00-19:00 seg-sáb, fuso America/Sao_Paulo, a última mensagem da IA na
 * segunda 2026-10-12 às 18:30. Cada subclasse liga a chave com {@code @TestPropertySource(properties = "assistente.retomada.ativo=true")}; a base
 * sozinha (sem a propriedade) é a chave desligada.
 */
@Import(BaseDoEnvioEmMassa.Duplos.class)
abstract class BaseDaRetomada extends BaseDaNuvem {

	static final DateTimeFormatter F = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	static final LocalDateTime SEGUNDA_1830 = LocalDateTime.of(2026, 10, 12, 18, 30);
	static final String TENTATIVAS = "[{\"apos_dias\":1,\"texto\":\"Oi! Ainda posso te ajudar?\"},{\"apos_dias\":3,\"texto\":\"Passando para saber se ficou alguma dúvida 🙂\"},"
			+ "{\"apos_dias\":7,\"texto\":\"Última mensagem por aqui, qualquer coisa é só chamar.\"}]";
	static final Set<DayOfWeek> SEG_SAB = Set.of(DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY, DayOfWeek.FRIDAY,
			DayOfWeek.SATURDAY);

	@Autowired
	protected LacoDaRetomada laco;
	@Autowired
	protected SorteioDeTeste sorteio;

	@BeforeEach
	void prepararRetomada() {
		sorteio.reiniciar();
		relogio.definir(SEGUNDA_1830);
		config(numA, "modo", "ia_primeiro", "fuso", "America/Sao_Paulo", "horario_json", "{}");
		config(numB, "modo", "ia_primeiro", "fuso", "America/Sao_Paulo", "horario_json", "{}");
		ligarRetomada(numA, TENTATIVAS, "09:00", "19:00", "[\"seg\",\"ter\",\"qua\",\"qui\",\"sex\",\"sab\"]");
	}

	// --- dados ---

	protected void ligarRetomada(long numeroId, String tentativasJson, String inicio, String fim, String diasJson) {
		jdbc.sql("DELETE FROM retomada_config WHERE numero_id = ?").param(numeroId).update();
		jdbc.sql("INSERT INTO retomada_config (numero_id, ligada, tentativas_json, janela_inicio, janela_fim, dias_semana_json, atualizado_em) "
				+ "VALUES (?, true, ?::jsonb, ?, ?, ?::jsonb, ?)").params(numeroId, tentativasJson, inicio, fim, diasJson, F.format(relogio())).update();
	}

	protected LocalDateTime relogio() {
		return LocalDateTime.ofInstant(relogio.instant(), br.com.confirmia.assistente.base.teste.RelogioDeTeste.ZONA);
	}

	/** Uma conversa em {@code ia} em que o contato escreveu 30 min antes da última mensagem da IA. */
	protected long retomavel(long numeroId, String jid, LocalDateTime ultimaDaIa) {
		long c = semearConversa(numeroId, jid, "Maria", "ia");
		semearMensagem(c, "user", "oi, quanto custa?", F.format(ultimaDaIa.minusMinutes(30)));
		semearMensagem(c, "assistant", "Olá! Posso ajudar.", F.format(ultimaDaIa));
		return c;
	}

	protected long retomavel(String jid) {
		return retomavel(numA, jid, SEGUNDA_1830);
	}

	protected int reservas() {
		return contar("retomada_envio", "");
	}

	protected int reservas(String estado) {
		return contar("retomada_envio", "estado = ?", estado);
	}

	protected void limite(String coluna, Object valor) {
		PostgresDeTeste.comoDono("UPDATE limite_do_cliente SET " + coluna + " = " + valor);
	}

	/** Anda o relógio de {@code de} a {@code ate} (inclusive) de {@code passo} em {@code passo}, uma volta do laço em cada parada; devolve os instantes em que algo saiu. */
	protected List<LocalDateTime> andar(LocalDateTime de, LocalDateTime ate, Duration passo) {
		var saidas = new ArrayList<LocalDateTime>();
		for (LocalDateTime t = de; !t.isAfter(ate); t = t.plus(passo)) {
			relogio.definir(t);
			int n = laco.voltar();
			for (int i = 0; i < n; i++) {
				saidas.add(t);
			}
		}
		return saidas;
	}

	/** Anda o relógio pelos instantes dados (em ordem), uma volta do laço em cada um; devolve os instantes em que algo saiu. */
	protected List<LocalDateTime> andarPor(java.util.NavigableSet<LocalDateTime> instantes) {
		var saidas = new ArrayList<LocalDateTime>();
		for (LocalDateTime t : instantes) {
			relogio.definir(t);
			int n = laco.voltar();
			for (int i = 0; i < n; i++) {
				saidas.add(t);
			}
		}
		return saidas;
	}

	/**
	 * Os instantes de uma caminhada: de {@code passo} em {@code passo}, mais cada minuto em torno de 08:57 a 09:03 e de 18:57 a 19:03 de todo dia (as
	 * bordas da janela) e cada minuto a até 3 min dos {@code focos}.
	 */
	protected static java.util.NavigableSet<LocalDateTime> grade(LocalDateTime de, LocalDateTime ate, Duration passo, LocalDateTime... focos) {
		var instantes = new java.util.TreeSet<LocalDateTime>();
		for (LocalDateTime t = de; !t.isAfter(ate); t = t.plus(passo)) {
			instantes.add(t);
		}
		for (LocalDate dia = de.toLocalDate(); !dia.isAfter(ate.toLocalDate()); dia = dia.plusDays(1)) {
			for (int m = -3; m <= 3; m++) {
				instantes.add(dia.atTime(9, 0).plusMinutes(m));
				instantes.add(dia.atTime(19, 0).plusMinutes(m));
			}
		}
		for (LocalDateTime foco : focos) {
			for (int m = -3; m <= 3; m++) {
				instantes.add(foco.plusMinutes(m));
			}
		}
		instantes.removeIf(t -> t.isBefore(de) || t.isAfter(ate));
		return instantes;
	}

	// --- o que a spec diz da agenda, escrito de novo aqui (não chama a produção) ---

	static boolean diaAberto(LocalDate dia, Set<DayOfWeek> dias, Set<LocalDate> feriados) {
		return dias.contains(dia.getDayOfWeek()) && !feriados.contains(dia);
	}

	static boolean aberta(LocalDateTime t, Set<DayOfWeek> dias, Set<LocalDate> feriados) {
		LocalTime h = t.toLocalTime();
		return diaAberto(t.toLocalDate(), dias, feriados) && !h.isBefore(LocalTime.of(9, 0)) && h.isBefore(LocalTime.of(19, 0));
	}

	/** A primeira abertura da janela a partir de {@code t} (09:00-19:00, inclusive no começo, exclusivo no fim). */
	static LocalDateTime proximaAbertura(LocalDateTime t, Set<DayOfWeek> dias, Set<LocalDate> feriados) {
		if (aberta(t, dias, feriados)) {
			return t;
		}
		LocalDate dia = t.toLocalDate();
		if (diaAberto(dia, dias, feriados) && t.toLocalTime().isBefore(LocalTime.of(9, 0))) {
			return dia.atTime(9, 0);
		}
		for (int i = 1; i < 60; i++) {
			if (diaAberto(dia.plusDays(i), dias, feriados)) {
				return dia.plusDays(i).atTime(9, 0);
			}
		}
		throw new IllegalStateException("janela nunca abre");
	}

	/** Quando a tentativa sai: o vencimento mais o sorteio, dentro da janela; fora dela, a próxima abertura (mais o sorteio, se o vencimento já estava fora). */
	static LocalDateTime esperado(LocalDateTime vencimento, int sorteioMin, Set<DayOfWeek> dias, Set<LocalDate> feriados) {
		if (aberta(vencimento, dias, feriados)) {
			LocalDateTime candidato = vencimento.plusMinutes(sorteioMin);
			return aberta(candidato, dias, feriados) ? candidato : proximaAbertura(candidato, dias, feriados);
		}
		return proximaAbertura(vencimento, dias, feriados).plusMinutes(sorteioMin);
	}

	static int sorteioDe(long conversaId, LocalDateTime inicio, int tentativa) {
		return AgendaDaRetomada.sorteioEmMinutos(conversaId, F.format(inicio), tentativa);
	}

	// --- HTTP ---

	protected static final String ROTA = "/api/atendimento/numeros/%d/retomada";

	protected MvcResult get(String url, String token) {
		var b = MockMvcRequestBuilders.get(url);
		if (token != null) {
			b.header("Authorization", "Bearer " + token);
		}
		return chamar(b);
	}

	protected MvcResult put(String url, String token, String corpo) {
		var b = MockMvcRequestBuilders.put(url).contentType(MediaType.APPLICATION_JSON).content(corpo.getBytes(java.nio.charset.StandardCharsets.UTF_8));
		if (token != null) {
			b.header("Authorization", "Bearer " + token);
		}
		return chamar(b);
	}

	protected JsonNode json(MvcResult r) {
		return corpo(r);
	}

	// --- banco como superusuário (passa por cima do RLS: a prova do que cada cliente tem) ---

	protected String doBanco(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}
}
