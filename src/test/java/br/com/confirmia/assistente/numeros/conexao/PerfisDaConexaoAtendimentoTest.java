package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/** CA07.20 no ATENDIMENTO: so opera atend-*; o aviso de duplicado cita so o nome da outra instancia, nunca o telefone. */
@TestPropertySource(properties = { "assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste" })
class PerfisDaConexaoAtendimentoTest extends BaseDeConexao {

	// port: test_ca35_10_atendimento_nao_reconecta_nem_avisa_numero_pessoal
	@Test
	void ca07_20_atendimento_nao_reconecta_nem_avisa_numero_do_pessoal() {
		long pessoal = semearNumero("b", "desconectado", "2026-10-12T09:00:00");
		evo.instancia("b", "close", null);
		verificacao.verificarNumeros();
		assertThat(connects()).isZero();
		assertThat(evo.chamadas("state").stream().filter(p -> p.caminho().endsWith("/b"))).isEmpty();
		assertThat(avisoDe(pessoal)).isNull();
	}

	// port: test_ca35_10_atendimento_opera_so_os_atend
	@Test
	void ca07_20_atendimento_reconecta_o_proprio_atend() {
		evo.qrNoConnect(false);
		semearNumero("atend-b", "desconectado", "2026-10-12T09:00:00");
		evo.instancia("atend-b", "close", null);
		verificacao.verificarNumeros();
		assertThat(connects()).isEqualTo(1);
		assertThat(evo.chamadas("connect").getFirst().caminho()).isEqualTo("/instance/connect/atend-b");
	}

	// port: test_ca08_8_instancia_do_pessoal_na_tabela_nao_e_operada (so /qr e /reconectar)
	@Test
	void ca07_20_rotas_sobre_numero_do_pessoal_dao_409_sem_pedido() {
		long id = semearNumero("b");
		evo.instancia("b", "close", null);
		espera(qr(id), 409, PerfisDaConexaoPessoalTest.OUTRO_PERFIL);
		espera(reconectar(id), 409, PerfisDaConexaoPessoalTest.OUTRO_PERFIL);
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void ca07_20_iniciar_conexao_de_instancia_do_pessoal_lanca_sem_pedido() {
		long id = semearNumero("b");
		assertThatThrownBy(() -> maquina.iniciarConexao(num(id), "manual", "close", null))
			.isInstanceOf(InstanciaDeOutroPerfil.class);
		assertThat(evo.pedidos()).isEmpty();
	}

	// port: test_ca35_10_aviso_de_duplicidade_do_atendimento_so_olha_os_proprios
	@Test
	void ca07_20_o_aviso_de_duplicado_cita_so_o_nome_da_instancia_do_outro_perfil() {
		long a = numero("atend-b", "open", "conectado", "2026-10-12T10:00:00");
		evo.instancias().get("atend-b").ownerJid = JID_A;
		evo.instancia("b", "open", JID_A); // do PESSOAL, fora do banco do atendimento
		verificacao.verificarNumeros();
		assertThat(avisoDe(a)).isEqualTo("Este celular também está conectado na instância b");
		assertThat(avisoDe(a)).doesNotContain("5500000000001");
	}

	@Test
	void ca07_20_guardar_qr_e_atualizar_status_ignoram_instancia_do_pessoal() {
		long id = semearNumero("b");
		estado.marcarPareamento(id);
		qrcode(id, qrPng(1));
		conexao(id, "close", 401);
		assertThat(estado.qrAtual("b")).isEmpty();
		assertThat(estado.motivoDaQueda("b")).isNull();
	}

	@Test
	void ca07_20_numero_inexistente_da_404_sem_evolution() {
		espera(qr(999999), 404, "Número não encontrado");
		espera(reconectar(999999), 404, "Número não encontrado");
		assertThat(evo.pedidos()).isEmpty();
	}
}
