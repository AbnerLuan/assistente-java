package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * CA12.28 e CA12.34: a carência do humano_primeiro, o #ia e o "devolver à IA" sem enviar nada ao cliente, o sombra que não envia, a
 * conferência sob a trava de envio e os comandos do atendente no chat consigo mesmo vistos pelo agendador. Portes de
 * test_spec06_ia_respondendo.py (o que a 12a não portou). O telefone do comando em unidades e o texto dos comandos são da 12a.
 */
@Timeout(240)
class ComandosEModosTest extends BaseDosPortesFinais {

	private long humano(String jid, String nome) {
		ligar("ia_primeiro");
		postar("atend-a", msg(jid).texto("oi").push(nome));
		esperarMensagens(numA, jid, 1);
		atendenteDiz(jid, "atend-a", "oi");
		esperarMensagens(numA, jid, 2);
		return conversaId(numA, jid);
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_2_atendente_dentro_da_carencia_nada_sai
	@Test
	void ca12_28_atendente_dentro_da_carencia_nada_sai() {
		ligar("humano_primeiro", "carencia_s", 120);
		cliente("Quero trocar um produto");
		vencer(60);
		atendente("Oi Maria, claro! Qual produto?");
		vencer(120);
		assertThat(pedidosNovos()).isZero();
		assertThat(empresa.quantos()).isZero();
		assertThat(envios()).isEmpty();
		assertThat(estadoDaConversa()).isEqualTo("humano");
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_2_sem_o_atendente_sai_depois_da_carencia
	@Test
	void ca12_28_sem_o_atendente_sai_depois_da_carencia() {
		ligar("humano_primeiro", "carencia_s", 120);
		cliente("vocês abrem sábado?");
		vencer(119);
		assertThat(pedidosNovos()).isZero();
		vencer(1);
		assertThat(rodarAgendador()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_spec06_ia_respondendo.py::test_sombra_continua_sem_enviar
	@Test
	void ca12_28_o_sombra_continua_sem_enviar_mesmo_com_a_resposta_transferir() {
		empresa.responder("transferir", Map.of("mensagem_cliente", "já te passo"));
		ligarSombra();
		cliente("oi");
		vencer();
		rodarAgendador();
		assertThat(envios()).isEmpty();
		assertThat(presencas()).isEmpty();
		assertThat(empresa.pedidos().getFirst().get("modo")).isEqualTo("sombra");
		assertThat(estadoDaConversa()).isEqualTo("ia");
	}

	// port: test_spec06_ia_respondendo.py::test_comando_ia_nao_envia_nada_ao_cliente
	@Test
	void ca12_28_o_comando_ia_nao_envia_nada_ao_cliente_e_a_ia_responde_a_partir_da_proxima_mensagem() {
		long c = humano(CLI, "Maria");
		cliente("e aí?");
		assertThat(responderEm(c)).isNull();
		comando("#ia 5542999990001");
		assertThat(responderEm(c)).isNull();
		vencer(60);
		assertThat(pedidosNovos()).isZero();
		assertThat(enviadasAo(CLI)).isEmpty();
		cliente("oi de novo");
		vencer();
		assertThat(pedidosNovos()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).hasSize(1);
	}

	// port: test_spec06_ia_respondendo.py::test_painel_devolver_a_ia_nao_envia_nada_ao_cliente
	@Test
	void ca12_28_devolver_a_ia_pelo_painel_nao_envia_nada_ao_cliente() {
		long c = humano(CLI, "Maria");
		cliente("e aí?");
		estado.mudarEstado(c, "ia", "painel");
		vencer(600);
		assertThat(pedidosNovos()).isZero();
		assertThat(envios()).isEmpty();
	}

	// port: test_spec06_ia_respondendo.py::test_bloqueio_enquanto_a_trava_de_envio_espera_outro_numero
	@ParameterizedTest
	@ValueSource(strings = { "responder", "transferir" })
	void ca12_34_bloqueio_enquanto_a_trava_de_envio_espera_outro_numero_nada_sai(String acao) {
		empresa.responder(acao, Map.of());
		ligar("ia_primeiro");
		cliente("oi");
		vencer();
		long c = convA();
		comTravaOcupada(() -> bloqueios.bloquear(numA, CLI, "colega"));
		assertThat(envios()).isEmpty();
		var p = pedidoUnico();
		assertThat(num(p.get("enviadas"))).isZero();
		assertThat(p.get("descartada_motivo")).isEqualTo("estado_mudou");
		assertThat(linhaDe(c).get("estado")).isEqualTo("silenciada");
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
	}

	// --- os comandos do atendente no chat consigo mesmo ---

	// port: test_spec06_ia_respondendo.py::test_ca06_7_ia_de_outro_numero_nao_vale
	@Test
	void ca12_28_ia_de_outro_numero_nao_vale() {
		long c = humano(CLI, "Maria");
		int antes = envios().size();
		postar("atend-b", msg(B_JID).deMim().texto("#ia 5542999990001").push("Eu"));
		esperarEnvios(antes + 1);
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		assertThat(enviadasAo(B_JID)).containsExactly("Não achei conversa com 5542999990001 neste número");
		postar("atend-b", msg(A_JID).texto("#ia 5542999990001"));
		aquietarAtendimento();
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_7_comando_em_grupo_e_ignorado
	@Test
	void ca12_28_comando_em_grupo_e_ignorado() {
		long c = humano(CLI, "Maria");
		int antes = envios().size();
		postar("atend-a", msg("120363000000000000@g.us").deMim().participant(A_JID).texto("#ia 5542999990001"));
		aquietarAtendimento();
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		assertThat(envios()).hasSize(antes);
	}

	// port: test_spec06_ia_respondendo.py::test_comando_telefone_em_varios_formatos
	@ParameterizedTest
	@ValueSource(strings = { "5542999990001", "+55 42 99999-0001", "(42) 99999-0001", "42999990001", "55 (42) 99999 0001", "+55.42.99999.0001" })
	void ca12_28_o_comando_ia_aceita_o_telefone_em_varios_formatos(String telefone) {
		long c = humano(CLI, "Maria");
		comando("#ia " + telefone);
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_12_nono_digito
	@Test
	void ca12_28_nono_digito_o_comando_sem_o_nove_acha_a_conversa_com_o_nove_e_responde_com_o_nome() {
		long c = humano("554299540171" + SUFIXO, "Joana");
		assertThat(comando("#ia 42 99954-0171")).isEqualTo("✅ IA reativada para Joana");
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_12_nono_digito_ao_contrario
	@Test
	void ca12_28_nono_digito_ao_contrario_o_comando_com_nove_acha_a_conversa_sem_o_nove() {
		long c = humano("5542999540171" + SUFIXO, "Maria");
		comando("#ia 554299540171");
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
	}

	// port: test_spec06_ia_respondendo.py::test_comando_em_maiusculas_vale
	@Test
	void ca12_28_comando_em_maiusculas_vale() {
		long c = humano(CLI, "Maria");
		comando("#IA 5542999990001");
		assertThat(linhaDe(c).get("estado")).isEqualTo("ia");
	}

	// port: test_spec06_ia_respondendo.py::test_telefone_sem_conversa
	@Test
	void ca12_28_telefone_sem_conversa_responde_que_nao_achou() {
		ligar("ia_primeiro");
		assertThat(comando("#ia 5542988887777")).isEqualTo("Não achei conversa com 5542988887777 neste número");
	}

	// port: test_spec06_ia_respondendo.py::test_texto_sem_hash_no_chat_consigo_mesmo_e_ignorado
	@Test
	void ca12_28_texto_sem_hash_no_chat_consigo_mesmo_e_ignorado() {
		ligar("ia_primeiro");
		comandoSemResposta("atend-a", A_JID, msg(A_JID).deMim().texto("lembrar de ligar pro fornecedor").push("Eu"));
		assertThat(envios()).isEmpty();
		assertThat(conversaId(numA, A_JID)).isNull();
	}

	// port: test_spec06_ia_respondendo.py::test_comando_sem_telefone_do_numero_e_ignorado
	@Test
	void ca12_28_comando_de_numero_sem_telefone_e_ignorado_fail_closed() {
		semearNumero("atend-c", "Sem telefone", 0, 1, "conectado", null, null);
		evo.instancia("atend-c", "open", "5500000000025" + SUFIXO);
		String jid = "5542933330000" + SUFIXO;
		comandoSemResposta("atend-c", jid, msg(jid).deMim().texto("#ia 5542999990001").push("Eu"));
		assertThat(envios()).isEmpty();
	}
}
