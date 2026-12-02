package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.Oferta;

/**
 * Volta de correções da AG6 (achados do revisor): aceitar uma oferta que já não é pendente nunca a ressuscita nem vira "marcado" (M1, B1); o mesmo "sim" repetido na volta é idempotente
 * (M2); a vaga espera a vez da primeira da ordem de chegada (B2, DG6.4); o texto que não sai desfaz a oferta (B3); a oferta já enviada vale com a lista desligada (B4); o aviso à equipe
 * (CAG6.6); contato bloqueado, ignorado ou "sem interesse" é pulado (CAG6.7); a lista desligada não grava vaga e descarta as pendentes (CAG6.8).
 */
class CorrecoesDaVoltaDaAg6Test extends BaseDaEspera {

	private static final String INICIO = "2026-10-22T15:00:00-03:00";

	@Autowired
	EnvioDaOferta envioDaOferta;

	private Oferta ofertaAberta(long conversa) {
		return espera.ofertaAberta(conversa, 1, quintaProxima(15, 0)).orElseThrow();
	}

	private long situacaoDoCompromissoDaOferta(String situacao) {
		return jdbc.sql("SELECT count(*) FROM agenda_compromisso WHERE wa_msg_id LIKE 'espera:%' AND situacao = ?").param(situacao).query(Long.class).single();
	}

	private void ofertarA(long conversa) {
		entrar(conversa, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);
	}

	// --- M1 e B1: aceitar o que já não é pendente ---

	@Test
	void m1_em_sugere_aceitar_a_oferta_que_a_equipe_cancelou_nao_a_ressuscita() {
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);
		Oferta lida = ofertaAberta(ana);
		// entre a leitura e o aceite a equipe cancela o pendente (a ocupação sai)
		operacoesDaAgenda.cancelar(lida.compromissoId(), Autor.painel(7));

		assertThatThrownBy(() -> espera.aceitar(lida, true, Autor.ia())).isInstanceOfSatisfying(ErroDaAgenda.class,
				e -> assertThat(e.codigo()).isEqualTo("horario_ocupado"));
		assertThat(situacaoDoCompromissoDaOferta("cancelado")).as("continua cancelado").isEqualTo(1);
		assertThat(situacaoDoCompromissoDaOferta("pendente")).isZero();
		assertThat(contarDaAgenda("agenda_ocupacao")).as("nenhuma ocupação nasce sem compromisso vivo").isZero();
	}

	@Test
	void m1_em_sugere_aceitar_a_oferta_expirada_nao_a_ressuscita_e_outro_pode_marcar_o_horario() {
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);
		Oferta lida = ofertaAberta(ana);
		relogio.avancar(Duration.ofMinutes(31));
		operacoesDaAgenda.expirarVencidos();

		assertThatThrownBy(() -> espera.aceitar(lida, true, Autor.ia())).isInstanceOfSatisfying(ErroDaAgenda.class,
				e -> assertThat(e.codigo()).isEqualTo("horario_ocupado"));
		assertThat(situacaoDoCompromissoDaOferta("pendente")).isZero();
		// o horário segue livre para outro: dois compromissos no mesmo horário nunca coexistem
		ocupar(quintaProxima(15, 0));
		assertThat(contarDaAgenda("agenda_ocupacao")).isEqualTo(1);
	}

	@Test
	void b1_fora_do_sugere_aceitar_a_oferta_expirada_devolve_horario_ocupado_e_nao_transicao_invalida() {
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);
		Oferta lida = ofertaAberta(ana);
		relogio.avancar(Duration.ofMinutes(31));
		operacoesDaAgenda.expirarVencidos();

		assertThatThrownBy(() -> espera.aceitar(lida, false, Autor.ia())).isInstanceOfSatisfying(ErroDaAgenda.class,
				e -> assertThat(e.codigo()).isEqualTo("horario_ocupado"));
		assertThat(situacaoDoCompromissoDaOferta("marcado")).isZero();
	}

	@Test
	void b1_o_sim_que_chega_entre_a_leitura_e_o_aceite_recebe_alternativas_pela_ferramenta() {
		ligar("ia_primeiro");
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);
		// a oferta é cancelada pela equipe sem que a conversa saiba; o "sim" chega depois
		operacoesDaAgenda.cancelar(ofertaAberta(ana).compromissoId(), Autor.painel(7));
		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", INICIO, "nome", "Ana")), responder("Esse horário acabou."));
		cicloCom("sim");

		String resultado = chamadas().getLast().json().path("messages").get(2).path("content").get(0).path("content").asString();
		assertThat(resultado).doesNotContain("transicao_invalida");
		assertThat(enviadasAo(CLI).stream().filter(t -> t.startsWith("Marcado")).count()).isZero();
	}

	// --- D1 (QA): sair da lista depois do aceite ---

	@Test
	void d1_sair_com_a_oferta_ja_aceita_nao_cancela_o_marcado_e_responde_409() {
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);
		Oferta lida = ofertaAberta(ana);
		long esperaId = lida.esperaId();
		operacoesDaAgenda.aprovar(lida.compromissoId(), Autor.ia());

		assertThatThrownBy(() -> espera.sair(esperaId, Autor.painel(7))).isInstanceOfSatisfying(ErroDaAgenda.class,
				e -> assertThat(e.codigo()).as(
						"a conferência assíncrona pode já ter encerrado a entrada como atendida (nao_encontrado); em qualquer caso sair não desfaz o horário")
						.isIn("transicao_invalida", "nao_encontrado"));
		assertThat(situacaoDoCompromissoDaOferta("marcado")).as("quem recebeu o horário continua com ele").isEqualTo(1);
		assertThat(contarDaAgenda("agenda_ocupacao")).isEqualTo(1);
	}

	@Test
	void d1_sair_com_a_oferta_ainda_pendente_cancela_o_pendente_e_a_entrada_sai() {
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);
		long esperaId = ofertaAberta(ana).esperaId();

		espera.sair(esperaId, Autor.painel(7));

		assertThat(situacaoDoCompromissoDaOferta("cancelado")).isEqualTo(1);
		assertThat(situacaoDaEntrada(esperaId)).isEqualTo("saiu");
		assertThat(contarDaAgenda("agenda_ocupacao")).isZero();
	}

	// --- M2: o mesmo "sim" na mesma volta ---

	@Test
	void m2_agenda_marcar_repetido_na_mesma_volta_depois_de_aceitar_a_oferta_devolve_o_mesmo_compromisso() {
		ligar("ia_primeiro");
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);
		long oferta = jdbc.sql("SELECT id FROM agenda_compromisso WHERE wa_msg_id LIKE 'espera:%'").query(Long.class).single();
		var marcar = Map.<String, Object>of("servico_id", 1, "inicio", INICIO, "nome", "Ana");

		roteiro(ferramenta("agenda_marcar", marcar), ferramenta("agenda_marcar", marcar), responder("Marcado: quinta, 22/10, às 15:00."));
		cicloCom("sim");

		String json = chamadas().getLast().json().toString();
		assertThat(json).doesNotContain("horario_ocupado");
		assertThat(json.split("\"compromisso_id\\\\\":" + oferta, -1).length - 1).as("as duas chamadas devolvem o mesmo compromisso").isGreaterThanOrEqualTo(2);
		assertThat(contarDaAgenda("agenda_compromisso")).as("nenhum compromisso novo").isEqualTo(2);
		assertThat(situacaoDoCompromissoDaOferta("marcado")).isEqualTo(1);
	}

	// --- B2: a vaga espera a vez da primeira da ordem de chegada ---

	@Test
	void b2_a_vaga_espera_o_numero_da_primeira_e_nao_pula_para_a_proxima_de_outro_numero() {
		semearAg("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numB + ", 1)");
		long ana = conversaDe(CLI, "Ana");
		long bia = semearConversa(numB, CLI2, "Bia", "ia");
		var a = entrar(ana, dias(), periodos());
		var b = entrar(bia, dias(), periodos());
		// o número da Ana está no espaçamento
		semearAg("INSERT INTO agenda_envio_numero (numero_id, proximo_envio_em) VALUES (" + numA + ", '" + relogio.instant().plusSeconds(120) + "')");
		liberar(ocupar(quintaProxima(15, 0)));

		assertThat(lacoDaEspera.voltarEmCadaCliente()).isZero();
		assertThat(enviadasAo(CLI2)).as("a Bia não leva a vaga por causa do número da Ana").isEmpty();
		assertThat(situacaoDaEntrada(b.id())).isEqualTo("ativa");
		assertThat(vagasPendentes()).as("a vaga fica esperando a vez").isEqualTo(1);

		assertThat(voltaDaEspera(300)).isEqualTo(1);
		assertThat(ofertasRecebidas(CLI)).as("a primeira da ordem de chegada leva a oferta").hasSize(1);
		assertThat(situacaoDaEntrada(a.id())).isEqualTo("ofertada");
		assertThat(situacaoDaEntrada(b.id())).isEqualTo("ativa");
	}

	@Test
	void b2_a_primeira_inelegivel_ou_sem_preferencia_compativel_ainda_e_pulada() {
		semearAg("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numB + ", 1)");
		long ana = conversaDe(CLI, "Ana");
		long bia = semearConversa(numB, CLI2, "Bia", "ia");
		// a Ana só quer terças (a vaga é uma quinta) e o número dela está no espaçamento: ela não segura a vaga
		entrar(ana, dias(java.time.DayOfWeek.TUESDAY), periodos());
		var b = entrar(bia, dias(), periodos());
		semearAg("INSERT INTO agenda_envio_numero (numero_id, proximo_envio_em) VALUES (" + numA + ", '" + relogio.instant().plusSeconds(120) + "')");
		liberar(ocupar(quintaProxima(15, 0)));

		lacoDaEspera.voltarEmCadaCliente();
		assertThat(situacaoDaEntrada(b.id())).isEqualTo("ofertada");
	}

	// --- B3: o texto que não pôde ser montado ---

	@Test
	void b3_texto_da_oferta_que_nao_monta_desfaz_a_oferta_na_hora() {
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);
		Oferta lida = ofertaAberta(ana);
		long esperaId = lida.esperaId();
		var semHorario = new Oferta(lida.esperaId(), 999_999L, lida.agendaId(), lida.conversaId(), lida.servicoId(), lida.inicio(), lida.ate(),
				lida.recursos());

		assertThat(envioDaOferta.enviar(semHorario, numA, CLI)).isEqualTo(EnvioDaOferta.DESFEITA);
		assertThat(situacaoDaEntrada(esperaId)).as("a entrada volta a esperar").isEqualTo("ativa");
	}

	// --- B4: a oferta enviada vale com a lista desligada depois ---

	@Test
	void b4_com_a_lista_desligada_depois_de_enviada_o_sim_dentro_do_prazo_aceita_a_oferta() {
		ligar("ia_primeiro");
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);
		semearAg("UPDATE agenda SET lista_de_espera = false WHERE id = 1");

		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", INICIO, "nome", "Ana")), responder("Marcado: quinta, 22/10, às 15:00."));
		cicloCom("sim");

		assertThat(situacaoDoCompromissoDaOferta("marcado")).as("o pendente enviado é honrado").isEqualTo(1);
		assertThat(contarDaAgenda("agenda_compromisso")).isEqualTo(2);
		assertThat(situacaoDaEntrada(jdbc.sql("SELECT id FROM agenda_espera").query(Long.class).single())).isEqualTo("atendida");
		// nenhuma oferta nova sai com a lista desligada
		entrar0(conversaDe(CLI2, "Bia"));
		liberar(ocupar(quintaProxima(16, 0)));
		assertThat(lacoDaEspera.voltarEmCadaCliente()).isZero();
	}

	/** Com a lista desligada a rota recusa a entrada; aqui a linha vai direto ao banco só para provar que nenhuma oferta sai. */
	private void entrar0(long conversaId) {
		semearAg("INSERT INTO agenda_espera (agenda_id, servico_id, conversa_id, situacao, origem, criado_em, valido_ate) VALUES (1, 1, " + conversaId
				+ ", 'ativa', 'painel', '" + relogio.instant() + "', '2026-11-15')");
	}

	// --- CAG6.6: os avisos ---

	@Test
	void cag6_6_o_aviso_lista_de_espera_reocupou_sai_uma_vez_ao_grupo() {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		ligar("ia_primeiro");
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);

		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", INICIO, "nome", "Ana")), responder("Marcado: quinta, 22/10, às 15:00."));
		cicloCom("sim");

		esperarAte(() -> enviadasAo(GRUPO_INTERNO).stream().anyMatch(t -> t.startsWith("✅ Lista de espera reocupou: Corte")), 15);
		lacoDaEspera.voltarEmCadaCliente();
		passarEVoltar(300);
		assertThat(enviadasAo(GRUPO_INTERNO).stream().filter(t -> t.startsWith("✅ Lista de espera reocupou")).count()).as("uma vez só").isEqualTo(1);
	}

	@Test
	void cag6_6_em_sugere_a_equipe_e_avisada_de_que_o_pendente_aguarda_aprovacao() {
		semearAg("UPDATE agenda SET modo_ia = 'sugere' WHERE id = 1");
		config(numA, "grupo_interno_jid", GRUPO_INTERNO);
		ligar("ia_primeiro");
		long ana = conversaDe(CLI, "Ana");
		ofertarA(ana);

		roteiro(ferramenta("agenda_marcar", Map.of("servico_id", 1, "inicio", INICIO, "nome", "Ana")), responder("Reservei, a equipe confirma."));
		cicloCom("sim");

		esperarAte(() -> enviadasAo(GRUPO_INTERNO).stream().anyMatch(t -> t.startsWith("⏳ Aguardando aprovação: Corte")), 15);
		assertThat(enviadasAo(GRUPO_INTERNO).stream().filter(t -> t.contains("Aguardando aprovação")).count()).isEqualTo(1);
	}

	// --- CAG6.7: contato inelegível é pulado ---

	@Test
	void cag6_7_contato_bloqueado_ignorado_ou_sem_interesse_e_pulado_e_o_proximo_leva_a_oferta() {
		long bloqueada = conversaDe(CLI, "Bia");
		long ignorada = conversaDe(CLI2, "Ivo");
		long semInteresse = conversaDe(CLI3, "Sem");
		long elegivel = conversaDe(CLI4, "Dan");
		var e1 = entrar(bloqueada, dias(), periodos());
		var e2 = entrar(ignorada, dias(), periodos());
		var e3 = entrar(semInteresse, dias(), periodos());
		var e4 = entrar(elegivel, dias(), periodos());
		semearAg("INSERT INTO bloqueio_contato (numero_id, jid, motivo, criado_em) VALUES (" + numA + ", '" + CLI + "', 'teste', now())");
		semearAg("INSERT INTO contato_ignorado (numero_id, contato, criado_em, criado_por) VALUES (" + numA + ", '" + CLI2.replace(SUFIXO, "")
				+ "', now(), 'teste')");
		semearAg("INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) VALUES (" + numA + ", '" + CLI3 + "', 'palavra', now())");
		liberar(ocupar(quintaProxima(15, 0)));

		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(enviadasAo(CLI2)).isEmpty();
		assertThat(enviadasAo(CLI3)).isEmpty();
		assertThat(ofertasRecebidas(CLI4)).hasSize(1);
		assertThat(situacaoDaEntrada(e1.id())).isEqualTo("ativa");
		assertThat(situacaoDaEntrada(e2.id())).isEqualTo("ativa");
		assertThat(situacaoDaEntrada(e3.id())).isEqualTo("ativa");
		assertThat(situacaoDaEntrada(e4.id())).isEqualTo("ofertada");
	}

	// --- CAG6.8: lista desligada ---

	@Test
	void cag6_8_com_a_lista_desligada_nenhuma_vaga_e_gravada() {
		semearAg("UPDATE agenda SET lista_de_espera = false WHERE id = 1");
		liberar(ocupar(quintaProxima(15, 0)));
		assertThat(contarDaAgenda("agenda_vaga")).isZero();
	}

	@Test
	void cag6_8_desligar_a_lista_descarta_as_vagas_pendentes_para_a_retencao_limpar() {
		entrar(conversaDe(CLI, "Ana"), dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		assertThat(vagasPendentes()).isEqualTo(1);
		semearAg("UPDATE agenda SET lista_de_espera = false WHERE id = 1");

		assertThat(lacoDaEspera.voltarEmCadaCliente()).isZero();
		assertThat(vagasPendentes()).isZero();
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_vaga WHERE processada_em IS NOT NULL").query(Long.class).single()).isEqualTo(1);
	}
}
