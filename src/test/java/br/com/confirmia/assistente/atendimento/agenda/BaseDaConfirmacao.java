package br.com.confirmia.assistente.atendimento.agenda;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Base dos testes da AG5 (confirmação, lembrete e faltas): a agenda da {@link BaseDaAgendaNaIa} (seg a sex 09:00-18:00 em São Paulo, Corte de 60 min com Carla) e o relógio na quinta
 * 15/10/2026 às 17:00 (a hora da confirmação da véspera; amanhã é sexta 16/10). Os compromissos entram direto no banco (com {@code criado_em} de cinco dias antes, para passar da regra das
 * 24 h). A Evolution é a falsa do loopback: nenhum WhatsApp real. O laço é chamado à mão ({@code voltarEmCadaCliente}); o tempo anda só pelo relógio de teste.
 */
public abstract class BaseDaConfirmacao extends BaseDaAgendaNaIa {

	protected static final ZoneId SP = ZoneId.of("America/Sao_Paulo");

	@Autowired
	protected LacoDaConfirmacao laco;

	@BeforeEach
	void quintaAs17() {
		relogio.definir(LocalDateTime.of(2026, 10, 15, 17, 0));
	}

	/** O instante local de São Paulo no dia 16/10 (sexta, o "amanhã" da base). */
	protected static Instant sexta(int hora, int minuto) {
		return LocalDateTime.of(2026, 10, 16, hora, minuto).atZone(SP).toInstant();
	}

	protected static Instant emSp(int dia, int hora, int minuto) {
		return LocalDateTime.of(2026, 10, dia, hora, minuto).atZone(SP).toInstant();
	}

	/** O relógio na sexta 16/10 à hora local de São Paulo. */
	protected void sextaAs(int hora, int minuto) {
		relogio.definir(LocalDateTime.of(2026, 10, 16, hora, minuto));
	}

	private static OffsetDateTime ts(Instant i) {
		return OffsetDateTime.ofInstant(i, ZoneOffset.UTC);
	}

	/** Um compromisso marcado com o serviço Corte e a Carla (sem ocupação: o teste não disputa horário), criado cinco dias antes do relógio. */
	protected long compromisso(String nome, @Nullable String telefone, @Nullable Long conversaId, Instant inicio, String situacao) {
		return compromissoCriadoEm(nome, telefone, conversaId, inicio, situacao, relogio.instant().minus(Duration.ofDays(5)));
	}

	protected long compromissoCriadoEm(String nome, @Nullable String telefone, @Nullable Long conversaId, Instant inicio, String situacao, Instant criadoEm) {
		return jdbc.sql(
				"INSERT INTO agenda_compromisso (agenda_id, servico_id, conversa_id, contato_nome, contato_telefone, inicio, fim, situacao, origem, criado_em, atualizado_em) "
						+ "VALUES (1, 1, ?, ?, ?, ?, ?, ?, 'painel', ?, ?) RETURNING id")
				.params(java.util.Arrays.asList(conversaId, nome, telefone, ts(inicio), ts(inicio.plus(Duration.ofHours(1))), situacao, ts(criadoEm),
						ts(criadoEm)))
				.query(Long.class).single();
	}

	protected long conversaDe(String jid, String apelido) {
		return semearConversa(numA, jid, apelido, "ia");
	}

	protected List<Map<String, Object>> linhasDeEnvio(long compromissoId, String tipo) {
		return jdbc.sql("SELECT estado, motivo, wa_msg_id, numero_id FROM agenda_envio WHERE compromisso_id = ? AND tipo = ? ORDER BY id")
				.params(compromissoId, tipo).query()
				.listOfRows();
	}

	/** O estado do envio do compromisso ({@code enviada}, {@code pulada}...) ou {@code null} se nada foi reservado. */
	protected @Nullable String estadoDoEnvio(long compromissoId, String tipo) {
		var linhas = linhasDeEnvio(compromissoId, tipo);
		return linhas.isEmpty() ? null : (String) linhas.getFirst().get("estado");
	}

	protected @Nullable String motivoDoEnvio(long compromissoId, String tipo) {
		var linhas = linhasDeEnvio(compromissoId, tipo);
		return linhas.isEmpty() ? null : (String) linhas.getFirst().get("motivo");
	}

	protected long eventosDoSistema(long compromissoId, String tipo) {
		return jdbc.sql("SELECT count(*) FROM agenda_evento WHERE compromisso_id = ? AND tipo = ? AND origem = 'sistema'").params(compromissoId, tipo)
				.query(Long.class)
				.single();
	}

	/** Anda o relógio {@code segundos} e dá uma volta; devolve quantos envios saíram. */
	protected int passarEVoltar(long segundos) {
		relogio.avancar(Duration.ofSeconds(segundos));
		return laco.voltarEmCadaCliente();
	}
}
