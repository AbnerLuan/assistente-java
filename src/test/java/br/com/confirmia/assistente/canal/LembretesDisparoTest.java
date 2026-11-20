package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agentes.DisparoDeLembretes;

/**
 * CA08.27 (D14): o disparo dos lembretes, só no PESSOAL. verificarUmaVez() lista os vencidos de conversa autorizada e dispara
 * cada um pelo canal do número da conversa, sob o lock e a trava de envio, marcando disparado_em só com o envio confirmado.
 * Fonte: agentes.py:84-136, test_ca02_7_*, test_lembrete_*, test_barreira_lembrete_* e test_qa_custos (lembrete e limite).
 */
@Timeout(120)
class LembretesDisparoTest extends BaseDoTratador {

	@Autowired
	private DisparoDeLembretes lembretes;

	private Map<String, Object> lembrete(long id) {
		return jdbc.sql("SELECT disparado_em, cancelado FROM lembrete WHERE id = ?").param(id).query().listOfRows().getFirst();
	}

	private boolean disparado(long id) {
		return lembrete(id).get("disparado_em") != null;
	}

	// port: test_ca02_7_lembrete_do_numero_2_sai_pela_instancia_2 e test_ca02_7_lembrete_real_pela_url_da_instancia_b
	@Test
	void ca08_27_vencido_e_autorizado_sai_uma_vez_pela_instancia_do_numero_da_conversa() {
		long beta = numeroBeta();
		long c = autorizadaEm(beta, CLIENTE);
		long l = semearLembrete(c, "tomar água", agoraMais(-60));
		lembretes.verificarUmaVez();
		assertThat(envios()).hasSize(1);
		assertThat(envios().getFirst().instancia()).isEqualTo(inst("beta"));
		assertThat(envios().getFirst().number()).isEqualTo(CLIENTE);
		assertThat(envios().getFirst().text()).isEqualTo("⏰ Lembrete: tomar água");
		assertThat(lembrete(l).get("disparado_em")).isEqualTo(agoraMais(0));
		assertThat(enviadasRegistradas(beta)).containsExactly("BOT1");
		lembretes.verificarUmaVez();
		assertThat(envios()).as("uma vez só").hasSize(1);
	}

	@Test
	void ca08_27_atrasado_mais_de_5_minutos_avisa_que_estava_fora_do_ar() {
		long c = autorizada(CLIENTE);
		semearLembrete(c, "remédio", agoraMais(-1800));
		lembretes.verificarUmaVez();
		assertThat(textosEnviados()).containsExactly("⏰ Lembrete: remédio\n(era para 12/10 às 09:30; eu estava fora do ar)");
	}

	@Test
	void ca08_27_o_limite_de_5_minutos_e_estrito() {
		long c = autorizada(CLIENTE);
		semearLembrete(c, "no limite", agoraMais(-300));
		semearLembrete(c, "passou", agoraMais(-301));
		lembretes.verificarUmaVez();
		assertThat(textosEnviados()).containsExactly("⏰ Lembrete: passou\n(era para 12/10 às 09:54; eu estava fora do ar)",
				"⏰ Lembrete: no limite");
	}

	@Test
	void ca08_27_futuro_cancelado_e_ja_disparado_nao_saem() {
		long c = autorizada(CLIENTE);
		long futuro = semearLembrete(c, "futuro", agoraMais(60));
		long cancelado = semearLembrete(c, "cancelado", agoraMais(-60));
		jdbc.sql("UPDATE lembrete SET cancelado = 1 WHERE id = ?").param(cancelado).update();
		long feito = semearLembrete(c, "feito", agoraMais(-60));
		jdbc.sql("UPDATE lembrete SET disparado_em = '2026-10-12T09:00:00' WHERE id = ?").param(feito).update();
		lembretes.verificarUmaVez();
		assertThat(envios()).isEmpty();
		assertThat(disparado(futuro)).isFalse();
		avancar(120);
		lembretes.verificarUmaVez();
		assertThat(textosEnviados()).containsExactly("⏰ Lembrete: futuro");
	}

	@Test
	void ca08_27_de_conversa_desautorizada_nao_sai_e_fica_pendente_ate_voltar() {
		long c = conversa(idPrincipal, CLIENTE, "individual", 0, "AGENTE", agenteAtivo(), 0, null);
		long l = semearLembrete(c, "pendente", agoraMais(-60));
		lembretes.verificarUmaVez();
		assertThat(envios()).isEmpty();
		assertThat(disparado(l)).isFalse();
		assertThat(lembrete(l).get("cancelado")).isEqualTo(0);
		jdbc.sql("UPDATE conversa SET autorizada = 1 WHERE id = ?").param(c).update();
		lembretes.verificarUmaVez();
		assertThat(textosEnviados()).containsExactly("⏰ Lembrete: pendente");
	}

	// port: test_lembrete_numero_indisponivel_nao_envia_nem_marca
	@ParameterizedTest
	@ValueSource(strings = { "inativo", "desconectado" })
	void ca08_27_numero_inativo_ou_desconectado_nao_envia_nem_marca_e_depois_de_24_h_cancela(String situacao) {
		long beta = numeroBeta();
		if (situacao.equals("inativo")) {
			jdbc.sql("UPDATE numero SET ativo = 0 WHERE id = ?").param(beta).update();
		}
		else {
			jdbc.sql("UPDATE numero SET status = 'desconectado' WHERE id = ?").param(beta).update();
		}
		long c = autorizadaEm(beta, CLIENTE);
		long recente = semearLembrete(c, "recente", agoraMais(-3600));
		long no_limite = semearLembrete(c, "24 h exatas", agoraMais(-86400));
		long velho = semearLembrete(c, "velho", agoraMais(-86401));
		lembretes.verificarUmaVez();
		assertThat(envios()).isEmpty();
		assertThat(disparado(recente) || disparado(no_limite) || disparado(velho)).isFalse();
		assertThat(lembrete(recente).get("cancelado")).isEqualTo(0);
		assertThat(lembrete(no_limite).get("cancelado")).as("passadas 24 h, não 24 h exatas").isEqualTo(0);
		assertThat(lembrete(velho).get("cancelado")).isEqualTo(1);
		assertThat(log.tem("WARNING", "Lembrete " + velho + " cancelado: o número da conversa ficou mais de 24 h sem poder enviar")).isTrue();
	}

	// port: test_lembrete_status_que_nao_segura
	@ParameterizedTest
	@ValueSource(strings = { "conectando", "desconhecido", "conectado" })
	void ca08_27_status_que_nao_segura_o_lembrete_envia(String status) {
		long beta = numeroBeta();
		jdbc.sql("UPDATE numero SET status = ? WHERE id = ?").params(status, beta).update();
		long c = autorizadaEm(beta, CLIENTE);
		long l = semearLembrete(c, "sai", agoraMais(-60));
		lembretes.verificarUmaVez();
		assertThat(textosEnviados()).containsExactly("⏰ Lembrete: sai");
		assertThat(disparado(l)).isTrue();
	}

	// port: test_lembrete_cancelado_enquanto_esperava_o_lock
	@Test
	void ca08_27_cancelado_enquanto_esperava_o_lock_nao_sai() throws Exception {
		long c = autorizada(CLIENTE);
		long l = semearLembrete(c, "vai cancelar", agoraMais(-60));
		// controle: um lembrete de outra conversa, no mesmo ciclo, sai (o ciclo funcionou; só o cancelado não)
		semearLembrete(autorizada(TERCEIRO), "controle", agoraMais(-60));
		var segurando = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var dono = Thread.ofVirtual().start(() -> locks.comLock(idPrincipal, CLIENTE, () -> {
			segurando.countDown();
			try {
				soltar.await(20, TimeUnit.SECONDS);
			}
			catch (InterruptedException erro) {
				Thread.currentThread().interrupt();
			}
			return null;
		}));
		assertThat(segurando.await(5, TimeUnit.SECONDS)).isTrue();
		var ciclo = Thread.ofVirtual().start(lembretes::verificarUmaVez);
		dormir(500);
		jdbc.sql("UPDATE lembrete SET cancelado = 1 WHERE id = ?").param(l).update();
		soltar.countDown();
		ciclo.join(35_000);
		dono.join(10_000);
		assertThat(textosEnviados()).containsExactly("⏰ Lembrete: controle");
		assertThat(disparado(l)).isFalse();
	}

	// port: test_barreira_lembrete_de_numero_do_outro_perfil_nao_sai e test_barreira_disparar_lembrete_direto_varias_vezes
	@Test
	void ca08_27_numero_do_outro_perfil_nao_envia_nao_mexe_e_loga_o_error_uma_vez_por_lembrete() {
		long alheio = semearNumero(atendimento() ? "alheia" : "atend-alheia", "Alheia", 0, 0, "desconectado", null, null);
		long ca = conversa(alheio, CLIENTE, "individual", 1, "AGENTE", agenteAtivo(), 0, null);
		long recente = semearLembrete(ca, "do outro perfil", agoraMais(-60));
		long antigo = semearLembrete(ca, "velho do outro perfil", agoraMais(-3 * 86400));
		long meu = semearLembrete(autorizada(TERCEIRO), "meu", agoraMais(-60));
		for (int i = 0; i < 3; i++) {
			lembretes.verificarUmaVez();
		}
		if (atendimento()) {
			assertThat(envios()).isEmpty();
			assertThat(disparado(meu)).isFalse();
		}
		else {
			assertThat(textosEnviados()).containsExactly("⏰ Lembrete: meu");
			assertThat(disparado(meu)).isTrue();
		}
		for (long id : new long[] { recente, antigo }) {
			assertThat(disparado(id)).isFalse();
			assertThat(lembrete(id).get("cancelado")).isEqualTo(0);
			assertThat(log.quantos("ERROR", "Lembrete " + id + " ignorado: a instância ")).as("lembrete " + id).isEqualTo(1);
		}
		assertThat(log.tem("ERROR", "do número da conversa é do outro perfil")).isTrue();
	}

	// port: test_lembrete_dispara_com_limite_estourado
	@Test
	void ca08_27_limite_estourado_nao_segura_lembrete() {
		long c = autorizada(CLIENTE);
		jdbc.sql("UPDATE conversa SET limite_diario_usd = 0 WHERE id = ?").param(c).update();
		inserirUso(c, CLIENTE, 5.0, hoje() + "T09:00:00");
		semearLembrete(c, "remédio", agoraMais(-60));
		lembretes.verificarUmaVez();
		assertThat(textosEnviados()).containsExactly("⏰ Lembrete: remédio");
		assertThat(conversaDe(c).get("limite_avisado_em")).isNull();
	}

	// port: test_lembrete_em_grupo_nao_grava_no_historico
	@Test
	void ca08_27_lembrete_em_grupo_sai_pelo_grupo_e_nao_grava_no_historico() {
		long g = grupo(GRUPO, false);
		semearLembrete(g, "reunião", agoraMais(-60));
		lembretes.verificarUmaVez();
		assertThat(envios()).hasSize(1);
		assertThat(envios().getFirst().number()).isEqualTo(GRUPO);
		assertThat(contar("mensagem", "conversa_id = ?", g)).isZero();
	}

	@Test
	void ca08_27_o_lembrete_so_sai_pelo_canal_do_proprio_perfil_e_nunca_por_atend() {
		long c = autorizada(CLIENTE);
		semearLembrete(c, "x", agoraMais(-60));
		lembretes.verificarUmaVez();
		// o AfterEach da base confere que nenhum pedido foi a instância do outro perfil
		assertThat(evo.chamadas("sendtext")).isNotEmpty().allMatch(p -> p.caminho().endsWith("/" + principal()));
	}
}
