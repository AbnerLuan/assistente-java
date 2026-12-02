package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

/**
 * CAG1.17: a retenção da agenda (prazo padrão de 365 dias) pelo {@code Retencao#expurgar}, com a chave geral da agenda desligada: o compromisso com {@code fim} há 365 dias e 1 segundo sai
 * com ocupações, eventos e envios; o de exatamente 365 dias fica; bloqueios, esperas encerradas e reservas sem compromisso seguem a mesma regra; o mapa de contagens do {@code expurgar} não
 * muda. O prazo inválido da subida está em {@code PrazoDaRetencaoDaAgendaTest}.
 */
class RetencaoDaAgendaTest extends BaseDoAtendimento {

	private static final LocalDateTime AGORA = LocalDateTime.of(2026, 11, 20, 4, 0, 0);
	private static final String LIMITE_LOCAL = AGORA.minusDays(365).toString();

	/** Um instante (no fuso do relógio de teste) a {@code segundos} do limite de retenção, como literal de timestamptz. */
	private static String quando(long segundos) {
		return "(timestamp '" + LIMITE_LOCAL + "' + interval '" + segundos + " seconds') AT TIME ZONE 'America/Sao_Paulo'";
	}

	private void compromisso(long id, long fimEmRelacaoAoLimite) {
		jdbc.sql(
				"INSERT INTO agenda_compromisso (id, agenda_id, servico_id, contato_nome, inicio, fim, situacao, origem, criado_em, atualizado_em) VALUES (?, 1, 1, 'Ana', "
						+ quando(fimEmRelacaoAoLimite - 3000) + ", " + quando(fimEmRelacaoAoLimite) + ", 'atendido', 'painel', now(), now())")
				.param(id).update();
		jdbc.sql("INSERT INTO agenda_ocupacao (compromisso_id, recurso_id, periodo) VALUES (?, 1, tstzrange(" + quando(fimEmRelacaoAoLimite - 1) + ", "
				+ quando(fimEmRelacaoAoLimite)
				+ ", '[)'))").param(id).update();
		jdbc.sql("INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (?, 'criado', 'painel', now())").param(id).update();
		jdbc.sql("INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em) VALUES (?, ?, 'lembrete', now(), now())")
				.params(numA, id).update();
	}

	private void bloqueio(long id, long fimEmRelacaoAoLimite) {
		jdbc.sql("INSERT INTO agenda_bloqueio (id, agenda_id, periodo, origem, criado_em) VALUES (?, 1, tstzrange(" + quando(fimEmRelacaoAoLimite - 3600) + ", "
				+ quando(fimEmRelacaoAoLimite)
				+ ", '[)'), 'painel', now())").param(id).update();
	}

	private void espera(long id, String situacao, long criadaEmRelacaoAoLimite, long conversaId) {
		jdbc.sql("INSERT INTO agenda_espera (id, agenda_id, conversa_id, servico_id, valido_ate, situacao, criado_em) VALUES (?, 1, ?, 1, '2027-01-01', ?, "
				+ quando(criadaEmRelacaoAoLimite) + ")")
				.params(id, conversaId, situacao).update();
	}

	private void envioSemCompromisso(long esperaId, String tipo, long reservadaEmRelacaoAoLimite) {
		jdbc.sql("INSERT INTO agenda_envio (numero_id, espera_id, tipo, referencia_inicio, reservada_em) VALUES (?, ?, ?, now(), "
				+ quando(reservadaEmRelacaoAoLimite) + ")")
				.params(numA, esperaId, tipo).update();
	}

	private long contar(String tabela) {
		return jdbc.sql("SELECT count(*) FROM " + tabela).query(Long.class).single();
	}

	@Test
	void cag1_17_o_que_passou_do_prazo_sai_e_o_prazo_exato_fica() {
		relogio.definir(AGORA);
		long c = semearConversa(numA, CLI, "Ana", "ia");
		jdbc.sql("INSERT INTO agenda (id, nome, fuso, criado_em, atualizado_em) VALUES (1, 'A', 'America/Sao_Paulo', now(), now())").update();
		jdbc.sql("INSERT INTO agenda_recurso (id, agenda_id, tipo, nome) VALUES (1, 1, 'profissional', 'Carla')").update();
		jdbc.sql("INSERT INTO agenda_servico (id, agenda_id, nome, duracao_min) VALUES (1, 1, 'Corte', 50)").update();
		compromisso(1, -1);
		compromisso(2, 0);
		compromisso(3, 3600);
		bloqueio(1, -1);
		bloqueio(2, 0);
		espera(1, "atendida", -1, c);
		espera(2, "expirada", -1, c);
		espera(3, "saiu", 0, c);
		espera(4, "ativa", -86400, c);
		// outra conversa: o índice parcial (conversa, serviço) só admite uma entrada aberta (ativa ou ofertada) por conversa
		espera(5, "ofertada", -86400, semearConversa(numA, "5542999990099@s.whatsapp.net", "Bia", "ia"));
		envioSemCompromisso(4, "oferta_da_espera", -1);
		envioSemCompromisso(4, "aviso_da_equipe", 0);

		var contagens = retencao.expurgar(AGORA);

		assertThat(contagens.keySet()).as("o mapa de contagens não ganha chave").containsExactly("mensagens", "pedidos", "comandos", "envios_painel",
				"envios_em_massa");
		assertThat(jdbc.sql("SELECT string_agg(id::text, ',' ORDER BY id) FROM agenda_compromisso").query(String.class).single()).isEqualTo("2,3");
		assertThat(jdbc.sql("SELECT string_agg(compromisso_id::text, ',' ORDER BY compromisso_id) FROM agenda_ocupacao").query(String.class).single())
				.as("ocupações saem em cascata").isEqualTo("2,3");
		assertThat(jdbc.sql("SELECT string_agg(compromisso_id::text, ',' ORDER BY compromisso_id) FROM agenda_evento").query(String.class).single())
				.isEqualTo("2,3");
		assertThat(jdbc.sql("SELECT string_agg(compromisso_id::text, ',' ORDER BY compromisso_id) FROM agenda_envio WHERE compromisso_id IS NOT NULL")
				.query(String.class).single())
				.isEqualTo("2,3");
		assertThat(jdbc.sql("SELECT string_agg(id::text, ',' ORDER BY id) FROM agenda_bloqueio").query(String.class).single()).isEqualTo("2");
		assertThat(jdbc.sql("SELECT string_agg(id::text, ',' ORDER BY id) FROM agenda_espera").query(String.class).single())
				.as("só as encerradas e antigas saem").isEqualTo("3,4,5");
		assertThat(jdbc.sql("SELECT string_agg(tipo, ',') FROM agenda_envio WHERE compromisso_id IS NULL").query(String.class).single())
				.as("a reserva sem compromisso de há 365 dias e 1 s sai")
				.isEqualTo("aviso_da_equipe");
		assertThat(contar("agenda_compromisso")).isEqualTo(2);
	}
}
