package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.Autor;

/**
 * Os efeitos dos eventos da agenda fora da IA: CAG4.6 (modo sugere: aviso ao grupo, aprovado e vencido), CAG4.15 ({@code proximo_passo} e linha do tempo), CAG4.12 (nada do contato nos
 * avisos, no {@code agenda_json}, no {@code dados_json} nem no log) e o varredor com a janela de 08:00 às 20:00.
 */
class EfeitosDaAgendaTest extends BaseDaAgendaNaIa {

	private static final String SENTINELA = "SENTINELA-DO-CONTATO-9X";

	@Autowired
	EfeitosDaAgenda efeitos;
	@Autowired
	LacoDosEfeitosDaAgenda laco;
	@Autowired
	br.com.confirmia.assistente.atendimento.painel.infra.ConsultaDoPainel painel;

	private long compromissoId() {
		return jdbc.sql("SELECT max(id) FROM agenda_compromisso").query(Long.class).single();
	}

	private long contar(String sql) {
		return jdbc.sql(sql).query(Long.class).single();
	}

	@Test
	void cag4_6_sugere_avisa_o_grupo_aprovado_confirma_ao_contato_uma_vez_e_vencido_transfere() {
		semearAg("UPDATE agenda SET modo_ia = 'sugere' WHERE id = 1");
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		ligar("ia_primeiro");
		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", "2026-10-19T15:00:00-03:00", "nome", "Ana")),
				responder("Reservei segunda, 19/10, às 15:00; a equipe confirma e te aviso."));
		cicloCom("quero cortar o cabelo " + SENTINELA);
		long id = compromissoId();
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = ?").param(id).query(String.class).single()).isEqualTo("pendente");
		esperarAte(() -> !enviadasAo(GRUPO_INTERNO).isEmpty(), 15);
		assertThat(enviadasAo(GRUPO_INTERNO)).containsExactly("⏳ Aguardando aprovação: Corte · segunda, 19/10, às 15:00 · Ana (aprove no painel)");
		assertThat(enviadasAo(CLI)).containsExactly("Reservei segunda, 19/10, às 15:00; a equipe confirma e te aviso.");
		esperarAte(() -> contar("SELECT count(*) FROM atendimento_evento WHERE tipo = 'agenda'") >= 1, 15);
		assertThat(jdbc.sql("SELECT situacao || '/' || nome || '/' || procedimento || '/' || evento_id FROM proximo_passo").query(String.class).single())
				.isEqualTo("pre_agendado/Ana/Corte/agenda:" + id);

		// aprovado pelo painel: o contato recebe a confirmação, uma vez só (mesmo pelo varredor)
		operacoesDaAgenda.aprovar(id, Autor.painel(7));
		esperarAte(() -> enviadasAo(CLI).size() >= 2, 15);
		assertThat(enviadasAo(CLI)).last().isEqualTo("Confirmado: Corte, segunda, 19/10, às 15:00. Até lá!");
		esperarAte(() -> contar("SELECT count(*) FROM agenda_envio WHERE tipo = 'efeitos_aplicados'") >= 2, 15);
		efeitos.varrer();
		assertThat(enviadasAo(CLI)).hasSize(2);
		assertThat(jdbc.sql("SELECT situacao FROM proximo_passo").query(String.class).single()).isEqualTo("marcado");
		assertThat(estadoDe(numA, CLI)).as("aprovar não transfere").isEqualTo("ia");

		// vencido às 03:00 (fora da janela): o grupo é avisado, o contato espera até as 08:00 e o varredor o manda uma vez
		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", "2026-10-20T10:00:00-03:00", "nome", "Ana")),
				responder("Reservei terça, 20/10, às 10:00."));
		cicloCom("outro horário, terça às 10h");
		long segundo = compromissoId();
		esperarAte(() -> enviadasAo(GRUPO_INTERNO).size() >= 2, 15);
		relogio.avancar(Duration.ofHours(12).plusMinutes(45));
		assertThat(operacoesDaAgenda.expirarVencidos()).isEqualTo(1);
		esperarAte(() -> enviadasAo(GRUPO_INTERNO).size() >= 3, 15);
		assertThat(enviadasAo(GRUPO_INTERNO)).last().isEqualTo("⌛ Venceu sem aprovação: Corte · terça, 20/10, às 10:00 · Ana");
		assertThat(enviadasAo(CLI)).as("fora da janela a mensagem ao contato espera").hasSize(3);
		esperarAte(() -> "humano".equals(estadoDe(numA, CLI)), 15);
		assertThat(estadoDe(numA, CLI)).as("mas a conversa passa para a equipe na hora (DG4.14)").isEqualTo("humano");
		assertThat(jdbc.sql("SELECT situacao FROM proximo_passo WHERE evento_id = ?").param("agenda:" + segundo).query(String.class).single())
				.isEqualTo("pre_agendado");

		relogio.avancar(Duration.ofHours(5));
		assertThat(laco.voltarEmCadaCliente()).isGreaterThanOrEqualTo(0);
		efeitos.varrer();
		assertThat(enviadasAo(CLI)).hasSize(4);
		assertThat(enviadasAo(CLI).getLast()).isEqualTo(configs.config(numA).mensagemTransferencia());
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(jdbc.sql("SELECT motivo_transferencia FROM atendimento_conversa").query(String.class).single()).isEqualTo("pre_agendamento");
		efeitos.varrer();
		assertThat(enviadasAo(CLI)).as("subir de novo não reenvia").hasSize(4);
		assertThat(enviadasAo(GRUPO_INTERNO)).hasSize(3);
	}

	@Test
	void cag4_15_remarcar_e_cancelar_pela_ia_atualizam_proximo_passo_e_linha_do_tempo() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		ligar("ia_primeiro");
		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", "2026-10-19T15:00:00-03:00", "nome", "Ana")),
				responder("Marcado: segunda, 19/10, às 15:00."));
		cicloCom("quero cortar");
		long id = compromissoId();
		esperarAte(() -> contar("SELECT count(*) FROM proximo_passo") == 1 && contar("SELECT count(*) FROM agenda_envio WHERE tipo = 'efeitos_aplicados'") >= 1,
				15);
		assertThat(jdbc.sql("SELECT situacao || '/' || procedimento FROM proximo_passo").query(String.class).single()).isEqualTo("marcado/Corte");
		assertThat(enviadasAo(GRUPO_INTERNO)).containsExactly("📅 Marcado pela IA: Corte · segunda, 19/10, às 15:00 · Ana");

		roteiro(ferramenta("agenda_remarcar", Map.of("compromisso_id", id, "novo_inicio", "2026-10-20T10:00:00-03:00")),
				responder("Remarcado para terça, 20/10, às 10:00."));
		cicloCom("pode ser terça às 10?");
		esperarAte(() -> enviadasAo(GRUPO_INTERNO).size() >= 2, 15);
		assertThat(enviadasAo(GRUPO_INTERNO)).last().isEqualTo("🔁 Remarcado pela IA: Corte · de segunda, 19/10, às 15:00 para terça, 20/10, às 10:00 · Ana");
		esperarAte(() -> jdbc.sql("SELECT preferencia_horario FROM proximo_passo").query(String.class).single().startsWith("terça"), 15);

		roteiro(ferramenta("agenda_cancelar", Map.of("compromisso_id", id)), responder("Cancelado o horário de terça, 20/10, às 10:00."));
		cicloCom("cancela por favor");
		esperarAte(() -> enviadasAo(GRUPO_INTERNO).size() >= 3, 15);
		assertThat(enviadasAo(GRUPO_INTERNO)).last().isEqualTo("❌ Cancelado pela IA: Corte · terça, 20/10, às 10:00 · Ana");
		esperarAte(() -> jdbc.sql("SELECT situacao FROM proximo_passo").query(String.class).single().equals("cancelado"), 15);
		esperarAte(() -> contar("SELECT count(*) FROM atendimento_evento WHERE tipo = 'agenda'") >= 3, 15);
		var linha = jdbc.sql("SELECT origem, dados_json::text AS d FROM atendimento_evento WHERE tipo = 'agenda' ORDER BY id").query().listOfRows();
		assertThat(linha).extracting(l -> l.get("origem")).containsOnly("ia");
		// o detalhe da conversa no painel já devolve o evento da agenda (a rota é a mesma; o texto sai no front)
		@SuppressWarnings("unchecked")
		var doDetalhe = (java.util.List<Map<String, Object>>) painel.detalhe(convA(), 50).orElseThrow().get("eventos");
		assertThat(doDetalhe).extracting(e -> e.get("tipo")).contains("agenda");
		assertThat(linha.stream().map(l -> l.get("d").toString()).toList())
				.anySatisfy(d -> assertThat(d).contains("\"acao\": \"cancelado\"").contains("\"compromisso_id\": " + id));
		assertThat(contar("SELECT count(*) FROM agenda_envio WHERE tipo = 'aviso_da_equipe'")).isEqualTo(3);
	}

	@Test
	void cag4_12_nada_do_contato_vai_para_aviso_agenda_json_dados_do_evento_ou_log() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		ligar("ia_primeiro");
		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", "2026-10-19T15:00:00-03:00", "nome", "Ana")), responder("Marcado."));
		cicloCom("meu telefone é 11 98888-7777 e " + SENTINELA);
		esperarAte(() -> contar("SELECT count(*) FROM agenda_envio WHERE tipo = 'efeitos_aplicados'") >= 1 && !enviadasAo(GRUPO_INTERNO).isEmpty(), 15);
		semearAg("UPDATE agenda_compromisso SET observacao = 'OBS-" + SENTINELA + "'");
		List<String> onde = new java.util.ArrayList<>(enviadasAo(GRUPO_INTERNO));
		onde.add(String.valueOf(pedidos().getLast().get("agenda_json")));
		onde.add(jdbc.sql("SELECT coalesce(string_agg(dados_json::text, ' '), '') FROM atendimento_evento WHERE tipo = 'agenda'").query(String.class).single());
		onde.add(jdbc.sql("SELECT coalesce(string_agg(nome || procedimento || preferencia_horario, ' '), '') FROM proximo_passo").query(String.class).single());
		onde.add(log.tudo());
		for (String texto : onde) {
			assertThat(texto).doesNotContain(SENTINELA).doesNotContain("98888");
		}
		assertThat(envios()).extracting(e -> e.text()).noneMatch(t -> t.contains("OBS-"));
	}
}
