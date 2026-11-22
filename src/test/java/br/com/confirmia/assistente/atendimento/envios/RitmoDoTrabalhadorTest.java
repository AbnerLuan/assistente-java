package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * CA16.7 (um item por ciclo, na ordem, ate concluir), CA16.8 (ritmo pelo Clock e pelo Monotonico, sem sleeps) e CA16.9 (janela e teto do
 * dia). O tempo anda SO pelo RelogioDeTeste (o monotonico anda junto), o sorteio e o SorteioDeTeste e a pausa do laco e a PausaDeTeste:
 * nenhum teste dorme. Portados de test_spec26_envio_massa.py (CA26.5, CA26.6). Nada sai pela Evolution real: so a falsa no loopback.
 */
class RitmoDoTrabalhadorTest extends BaseDoEnvioEmMassa {

	/** O sorteio de producao (SecureRandom), construtor sem argumentos. */
	private final SorteioSeguro sorteioSeguro = new SorteioSeguro();

	private String daqui(long segundosDepoisDeAgora) {
		return agoraMais(segundosDepoisDeAgora);
	}

	// --- CA16.7 ---

	@Test
	void ca16_7_cada_item_sai_uma_vez_na_ordem_e_o_lote_conclui() { // port: test_ca26_5_cada_item_sai_uma_vez_na_ordem_e_o_lote_conclui
		long id = novoLote("numeros", List.of(tel(1), tel(2), tel(3)));
		for (int i = 0; i < 12; i++) {
			em(200);
		}
		assertThat(enviados()).containsExactly(tel(1), tel(2), tel(3));
		assertThat(estados(id)).containsExactly("enviado", "enviado", "enviado");
		var l = lote(id);
		assertThat(l.get("estado")).isEqualTo("concluido");
		assertThat(l.get("encerrado_em")).isNotNull();
		assertThat(l.get("proximo_envio_em")).isNull();
		assertThat(itens(id)).allSatisfy(i -> {
			assertThat(i.get("wa_msg_id")).isNotNull();
			assertThat(i.get("mensagem_id")).isNotNull();
			assertThat(i.get("enviado_em")).isNotNull();
		});
		for (int i = 0; i < 3; i++) {
			em(400);
		}
		assertThat(totalDeEnvios()).isEqualTo(3);
		// pela instancia do numero do lote, com o texto do lote
		assertThat(instanciasDosEnvios()).containsOnly("atend-a");
		assertThat(envios()).extracting(Enviado::text).containsOnly(TEXTO);
	}

	@Test
	void ca16_7_um_item_por_ciclo_por_lote_e_o_ciclo_devolve_quantos_lotes_processou() {
		novoLote("numeros", tels(1, 3));
		novoLote("numero_id", numB, "numeros", tels(1, 3));
		assertThat(ciclo()).isEqualTo(2);
		assertThat(totalDeEnvios()).as("um item de cada lote").isEqualTo(2);
		assertThat(instanciasDosEnvios()).containsExactlyInAnyOrder("atend-a", "atend-b");
		assertThat(enviados()).containsOnly(tel(1));
		assertThat(ciclo()).as("os dois lotes esperam o intervalo").isZero();
	}

	@Test
	void ca16_7_antes_de_proximo_envio_em_nenhum_ciclo_envia_e_o_30o_segundo_envia() { // port: test_ca26_5_item_sem_ciclo_devido_...
		novoLote();
		assertThat(ciclo()).isEqualTo(1);
		assertThat(totalDeEnvios()).isEqualTo(1);
		for (int i = 0; i < 29; i++) {
			avancar(1);
			assertThat(ciclo()).as("segundo " + (i + 1)).isZero();
		}
		assertThat(totalDeEnvios()).isEqualTo(1);
		avancar(1);
		assertThat(ciclo()).isEqualTo(1);
		assertThat(totalDeEnvios()).isEqualTo(2);
	}

	@Test
	void ca16_7_tomar_e_compare_and_set_e_deixa_o_lote_tomado_por_120_s() { // port: test_ca26_5_dois_processos_com_a_mesma_fotografia_...
		long id = novoLote();
		String foto = s(lote(id).get("proximo_envio_em"));
		assertThat(trabalhador.tomar(id, foto)).isTrue();
		assertThat(trabalhador.tomar(id, foto)).as("o segundo processo viu a mesma fotografia").isFalse();
		assertThat(s(lote(id).get("proximo_envio_em"))).isEqualTo(daqui(120));
		assertThat(totalDeEnvios()).isZero();
	}

	@Test
	void ca16_7_tomar_so_vale_para_lote_em_andamento() {
		long id = novoLote();
		String foto = s(lote(id).get("proximo_envio_em"));
		acao(id, "pausar");
		assertThat(trabalhador.tomar(id, foto)).isFalse();
	}

	@Test
	void ca16_7_lote_com_item_enviando_nao_e_devido() {
		long id = novoLote("numeros", tels(1, 2));
		assertThat(trabalhador.devidos()).containsExactly(id);
		jdbc.sql("UPDATE atendimento_envio_item SET estado = 'enviando', reservado_em = ? WHERE lote_id = ? AND ordem = 0").params(daqui(0), id).update();
		assertThat(trabalhador.devidos()).isEmpty();
	}

	@Test
	void ca16_7_o_menor_ordem_pendente_sai_primeiro() {
		long id = novoLote("numeros", tels(1, 3));
		jdbc.sql("UPDATE atendimento_envio_item SET estado = 'pulado', motivo = 'sem_whatsapp' WHERE lote_id = ? AND ordem = 0").param(id).update();
		ciclo();
		assertThat(enviados()).containsExactly(tel(2));
	}

	// --- CA16.8 ---

	@Test
	void ca16_8_cada_envio_agenda_agora_mais_randint_min_max() { // port: test_ca26_6_cada_envio_agenda_agora_mais_randint_min_max
		sorteio.intervalo = 77;
		long id = novoLote("intervalo_min_s", 40, "intervalo_max_s", 90);
		assertThat(sorteio.chamadas).extracting(SorteioDeTeste.Chamada::a, SorteioDeTeste.Chamada::b)
			.containsExactly(org.assertj.core.groups.Tuple.tuple(0, 40));
		ciclo();
		assertThat(sorteio.ultima()).isEqualTo(new SorteioDeTeste.Chamada(40, 90));
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo(daqui(77));
	}

	@Test
	void ca16_8_intervalo_real_entre_dois_envios_fica_em_min_max_com_o_sorteio_seguro() { // port: test_ca26_6_intervalo_real_...
		sorteio.delegado = sorteioSeguro;
		long id = novoLote("numeros", tels(1, 7), "intervalo_min_s", 30, "intervalo_max_s", 40);
		var saidas = new ArrayList<Integer>();
		for (int segundo = 0; segundo < 400; segundo++) {
			int antes = totalDeEnvios();
			ciclo();
			if (totalDeEnvios() > antes) {
				saidas.add(segundo);
			}
			avancar(1);
		}
		assertThat(saidas).hasSize(7);
		assertThat(saidas.get(0)).as("o primeiro espera randint(0, min)").isLessThanOrEqualTo(30);
		for (int i = 1; i < saidas.size(); i++) {
			assertThat(saidas.get(i) - saidas.get(i - 1)).isBetween(30, 40);
		}
		assertThat(estadoDoLote(id)).isEqualTo("concluido");
	}

	@Test
	void ca16_8_depois_de_pular_um_item_o_proximo_vem_em_5_s() { // port: test_ca26_8_sem_whatsapp_pulado_...
		evo.semWhatsapp(tel(1));
		long id = novoLote("numeros", tels(1, 2));
		ciclo();
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo(daqui(5));
		em(4);
		assertThat(totalDeEnvios()).isZero();
		em(1);
		assertThat(enviados()).containsExactly(tel(2));
	}

	@Test
	void ca16_8_evolution_fora_ou_conexao_que_nao_abriu_o_lote_tenta_em_60_s() { // D5 (NOVA_TENTATIVA_S)
		evo.falhar("numeros", "500");
		long id = novoLote("numeros", tels(1, 2));
		ciclo();
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo(daqui(60));
		em(59);
		assertThat(totalDeEnvios()).isZero();
		evo.curar("numeros");
		em(1);
		assertThat(enviados()).containsExactly(tel(1));
	}

	@Test
	void ca16_8_rodar_chama_ciclo_pausa_5_s_e_repete_sem_dormir() {
		long id = novoLote("numeros", tels(1, 3));
		pausa.paraDepoisDe = 3;
		trabalhador.rodar();
		assertThat(pausa.voltas.get()).isEqualTo(3);
		assertThat(pausa.pedidas).containsOnly(java.time.Duration.ofSeconds(5));
		assertThat(Thread.interrupted()).as("a PausaDeTeste interrompeu a thread para o laco voltar").isTrue();
		assertThat(totalDeEnvios()).as("o relogio nao andou: so o primeiro item saiu, uma vez").isEqualTo(1);
		assertThat(estados(id)).containsExactly("enviado", "pendente", "pendente");
	}

	@Test
	void ca16_8_excecao_no_ciclo_grava_o_erro_e_o_laco_continua() { // port: test_ca26_10_o_ciclo_do_trabalhador_sobrevive_a_excecao
		long id = novoLote("numeros", tels(1, 3));
		jdbc.sql("CREATE TRIGGER quebra_lote BEFORE UPDATE ON atendimento_envio_lote BEGIN SELECT RAISE(ABORT, 'boom'); END").update();
		pausa.paraDepoisDe = 3;
		pausa.aoEsperar = () -> jdbc.sql("DROP TRIGGER IF EXISTS quebra_lote").update();
		trabalhador.rodar();
		assertThat(Thread.interrupted()).isTrue();
		assertThat(log.quantos("ERROR", "Envio em massa: falha no ciclo do trabalhador")).isGreaterThanOrEqualTo(1);
		assertThat(pausa.voltas.get()).isEqualTo(3);
		assertThat(totalDeEnvios()).as("curado o banco, o laco seguiu e enviou").isEqualTo(1);
		assertThat(estados(id).getFirst()).isEqualTo("enviado");
		assertThat(log.tudo()).doesNotContain(TEXTO).doesNotContain(tel(1));
	}

	@Test
	void ca16_8_o_laco_nunca_roda_sozinho_no_profile_test() { // CA16.1: tarefas-de-fundo=false
		novoLote("numeros", tels(1, 2));
		avancar(300);
		assertThat(pausa.voltas.get()).isZero();
		assertThat(totalDeEnvios()).as("zero sendText ate o teste chamar ciclo()").isZero();
		assertThat(evo.chamadas("numeros")).isEmpty();
		ciclo();
		assertThat(totalDeEnvios()).isEqualTo(1);
	}

	// --- CA16.9: janela e teto ---

	@Test
	void ca16_9_fora_da_janela_nada_sai_e_ao_abrir_espera_randint_0_min() { // port: test_ca26_6_fora_da_janela_...
		definir(2026, 10, 12, 21, 0, 0);
		long id = novoLote();
		ciclo();
		assertThat(totalDeEnvios()).isZero();
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo("2026-10-13T08:00:00");
		definir(2026, 10, 13, 7, 59, 59);
		ciclo();
		assertThat(totalDeEnvios()).isZero();
		definir(2026, 10, 13, 8, 0, 0);
		ciclo();
		assertThat(totalDeEnvios()).isEqualTo(1);
		assertThat(sorteio.chamadas).contains(new SorteioDeTeste.Chamada(0, 30));
		assertThat(evo.chamadas("numeros")).as("fora da janela nem a verificacao sai").hasSize(1);
	}

	@Test
	void ca16_9_abertura_com_deslocamento_aleatorio() { // port: test_ca26_6_abertura_com_deslocamento_aleatorio
		sorteio.zero = 17;
		definir(2026, 10, 12, 21, 0, 0);
		long id = novoLote();
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo("2026-10-12T21:00:17");
		definir(2026, 10, 12, 21, 0, 17);
		ciclo();
		assertThat(totalDeEnvios()).isZero();
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo("2026-10-13T08:00:17");
		definir(2026, 10, 13, 8, 0, 16);
		ciclo();
		assertThat(totalDeEnvios()).isZero();
		definir(2026, 10, 13, 8, 0, 17);
		ciclo();
		assertThat(totalDeEnvios()).isEqualTo(1);
	}

	@Test
	void ca16_9_antes_de_abrir_no_mesmo_dia_espera_a_abertura_de_hoje() { // port: test_ca26_6_antes_de_abrir_no_mesmo_dia_...
		definir(2026, 10, 12, 5, 0, 0);
		long id = novoLote();
		ciclo();
		assertThat(totalDeEnvios()).isZero();
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo("2026-10-12T08:00:00");
		definir(2026, 10, 12, 8, 0, 0);
		ciclo();
		assertThat(totalDeEnvios()).isEqualTo(1);
	}

	@Test
	void ca16_9_inicio_inclusivo_fim_exclusivo_o_envio_das_19h59_sai_e_as_20h00_nao() { // port: test_ca26_6_virada_da_janela_...
		sorteio.intervalo = 30;
		definir(2026, 10, 12, 19, 59, 0);
		long id = novoLote("numeros", tels(1, 2));
		ciclo();
		assertThat(totalDeEnvios()).isEqualTo(1);
		definir(2026, 10, 12, 20, 0, 0);
		ciclo();
		definir(2026, 10, 12, 23, 0, 0);
		ciclo();
		assertThat(totalDeEnvios()).isEqualTo(1);
		assertThat(s(lote(id).get("proximo_envio_em"))).startsWith("2026-10-13T08:00");
		definir(2026, 10, 13, 8, 1, 0);
		ciclo();
		assertThat(totalDeEnvios()).isEqualTo(2);
		assertThat(estadoDoLote(id)).isEqualTo("concluido");
	}

	@Test
	void ca16_9_janela_propria_do_lote_vale() { // port: test_ca26_6_janela_propria_do_lote_vale
		definir(2026, 10, 12, 10, 0, 0);
		novoLote("janela_inicio", "12:00", "janela_fim", "14:00");
		ciclo();
		assertThat(totalDeEnvios()).isZero();
		definir(2026, 10, 12, 12, 0, 0);
		ciclo();
		assertThat(totalDeEnvios()).isEqualTo(1);
	}

	private void semearEnviados(long numeroId, int quantos, String quando, int base) {
		var telefones = new ArrayList<String>();
		for (int n = 0; n < quantos; n++) {
			telefones.add(String.format("55119%08d", base + n));
		}
		inserirLote(numeroId, "concluido", quando, telefones, "enviado", quando, null, null);
	}

	@Test
	void ca16_9_teto_de_500_por_numero_somando_lotes_segura_ate_o_dia_seguinte() { // port: test_ca26_6_teto_de_500_por_numero_...
		sorteio.intervalo = 30;
		semearEnviados(numA, 498, daqui(-3 * 3600), 0);
		long primeiro = novoLote("numeros", List.of(tel(1)));
		ciclo();
		assertThat(estados(primeiro)).containsExactly("enviado");
		assertThat(estadoDoLote(primeiro)).isEqualTo("concluido");
		assertThat(envio.enviadosHoje(numA)).isEqualTo(499);
		long segundo = novoLote("numeros", tels(2, 4));
		ciclo();
		assertThat(envio.enviadosHoje(numA)).isEqualTo(500);
		em(30);
		em(30);
		assertThat(enviados()).containsExactly(tel(1), tel(2));
		assertThat(estados(segundo)).containsExactly("enviado", "pendente", "pendente");
		assertThat(s(lote(segundo).get("proximo_envio_em"))).startsWith("2026-10-13T08:00");
		definir(2026, 10, 13, 8, 0, 0);
		ciclo();
		assertThat(enviados().getLast()).isEqualTo(tel(3));
		assertThat(envio.enviadosHoje(numA)).isEqualTo(1);
	}

	@Test
	void ca16_9_teto_nao_conta_o_dia_anterior_nem_outro_numero_nem_pulados() { // port: test_ca26_6_teto_nao_conta_...
		semearEnviados(numA, 500, daqui(-86400), 0);
		semearEnviados(numB, 500, daqui(0), 600);
		var pulados = new ArrayList<String>();
		for (int n = 0; n < 50; n++) {
			pulados.add(String.format("55119%08d", 900 + n));
		}
		inserirLote(numA, "concluido", daqui(0), pulados, "pulado", daqui(0), null, null);
		assertThat(envio.enviadosHoje(numA)).isZero();
		assertThat(envio.enviadosHoje(numB)).isEqualTo(500);
		long a = novoLote("numeros", List.of(tel(1)));
		ciclo();
		assertThat(estados(a)).containsExactly("enviado");
		long b = novoLote("numero_id", numB, "numeros", List.of(tel(1)));
		ciclo();
		assertThat(estados(b)).containsExactly("pendente");
		assertThat(s(lote(b).get("proximo_envio_em"))).startsWith("2026-10-13T08:00");
	}

	@Test
	void ca16_9_teto_conta_enviando_e_incerto() { // port: test_ca26_6_teto_conta_enviando_e_incerto
		var primeiros = new ArrayList<String>();
		var segundos = new ArrayList<String>();
		for (int n = 0; n < 250; n++) {
			primeiros.add(String.format("55119%08d", n));
			segundos.add(String.format("55119%08d", 500 + n));
		}
		inserirLote(numA, "concluido", null, primeiros, "incerto", daqui(0), null, null);
		inserirLote(numA, "concluido", null, segundos, "enviando", daqui(0), null, null);
		assertThat(envio.enviadosHoje(numA)).isEqualTo(500);
	}

	@Test
	void ca16_9_a_meia_noite_o_teto_zera() { // port: test_ca26_6_virada_do_dia_zera_o_teto
		definir(2026, 10, 12, 21, 0, 0);
		semearEnviados(numA, 500, daqui(-2 * 3600), 0);
		long id = novoLote("numeros", List.of(tel(1)));
		ciclo();
		assertThat(estados(id)).containsExactly("pendente");
		definir(2026, 10, 13, 0, 0, 1);
		assertThat(envio.enviadosHoje(numA)).isZero();
		definir(2026, 10, 13, 8, 0, 0);
		ciclo();
		assertThat(estados(id)).containsExactly("enviado");
	}

	@Test
	void ca16_9_pausa_e_retomada_nao_encurtam_o_intervalo() { // port: test_ca26_6_pausa_e_retomada_nao_encurtam_o_intervalo
		sorteio.intervalo = 150;
		long id = novoLote();
		ciclo();
		String esperado = daqui(150);
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo(esperado);
		avancar(2);
		acao(id, "pausar");
		avancar(1);
		assertThat(acao(id, "retomar").status()).isEqualTo(200);
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo(esperado);
		em(100);
		assertThat(totalDeEnvios()).isEqualTo(1);
		em(50);
		assertThat(totalDeEnvios()).isEqualTo(2);
	}

	@Test
	void ca16_9_pausa_longa_retoma_com_agora_mais_randint_0_min() { // port: test_ca26_6_pausa_longa_retoma_com_agora_mais_randint_0_min
		sorteio.intervalo = 150;
		sorteio.zero = 7;
		long id = novoLote("intervalo_min_s", 60, "intervalo_max_s", 200);
		em(7);
		assertThat(totalDeEnvios()).isEqualTo(1);
		acao(id, "pausar");
		avancar(3000);
		acao(id, "retomar");
		assertThat(sorteio.ultima()).isEqualTo(new SorteioDeTeste.Chamada(0, 60));
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo(daqui(7));
		ciclo();
		assertThat(totalDeEnvios()).isEqualTo(1);
		em(7);
		assertThat(totalDeEnvios()).isEqualTo(2);
	}

	// --- CA16.8: varreduras do codigo ---

	@Test
	void ca16_8_nenhum_teste_do_pacote_usa_thread_sleep_nem_espera_real() throws Exception {
		var pasta = java.nio.file.Path.of("src/test/java/br/com/confirmia/assistente/atendimento/envios");
		String proibido1 = "Thread" + ".sleep";
		String proibido2 = "dormir" + "(";
		String proibido3 = "assentar" + "()";
		try (var arquivos = java.nio.file.Files.list(pasta)) {
			for (var arquivo : arquivos.filter(a -> a.toString().endsWith(".java")).toList()) {
				String fonte = java.nio.file.Files.readString(arquivo);
				assertThat(fonte).as(arquivo.getFileName().toString()).doesNotContain(proibido1).doesNotContain(proibido2).doesNotContain(proibido3);
			}
		}
	}
}
