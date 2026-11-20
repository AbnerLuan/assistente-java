package br.com.confirmia.assistente.numeros.conexao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import br.com.confirmia.assistente.numeros.EvolutionFalsa;
import br.com.confirmia.assistente.numeros.NumerosComEvolution;
import br.com.confirmia.assistente.numeros.evolution.ClienteEvolution;
import br.com.confirmia.assistente.numeros.evolution.ErroEvolution;
import br.com.confirmia.assistente.numeros.evolution.InstanciaJaExiste;

/**
 * D11 da spec 07: {@code criar}, {@code qr} e {@code instancias} do ClienteEvolution contra a EvolutionFalsa no loopback
 * (portam evolution_admin.criar, qr e instancias). Nenhum corpo de resposta vai para o log.
 */
@ExtendWith(OutputCaptureExtension.class)
class ClienteEvolutionConexaoTest extends NumerosComEvolution {

	@Autowired
	private ClienteEvolution cliente;

	@Test
	void ca07_1_criar_manda_o_corpo_exato_e_devolve_o_qr_da_criacao() {
		String qr = cliente.criar("joao-vendas", "tok-sintetico");
		assertThat(qr).isEqualTo("data:image/png;base64," + EvolutionFalsa.qr(1));
		var p = evo.chamadas("create").getFirst();
		assertThat(p.metodo()).isEqualTo("POST");
		assertThat(p.caminho()).isEqualTo("/instance/create");
		assertThat(p.header("apikey")).isEqualTo(EvolutionFalsa.CHAVE);
		assertThat(p.json().propertyNames()).containsExactly("instanceName", "token", "integration", "qrcode");
		assertThat(p.json().get("instanceName").asString()).isEqualTo("joao-vendas");
		assertThat(p.json().get("token").asString()).isEqualTo("tok-sintetico");
		assertThat(p.json().get("integration").asString()).isEqualTo("WHATSAPP-BAILEYS");
		assertThat(p.json().get("qrcode").asBoolean()).isTrue();
	}

	@ParameterizedTest
	@ValueSource(strings = { "emuso-400", "emuso-403", "emuso-409", "emuso-caixa" })
	void ca07_3_criar_com_already_in_use_em_400_403_409_da_instancia_ja_existe(String modo) {
		evo.falhar("create", modo);
		assertThatThrownBy(() -> cliente.criar("joao-vendas", "t")).isInstanceOf(InstanciaJaExiste.class)
			.isNotInstanceOf(ErroEvolution.class);
	}

	@Test
	void ca07_3_criar_nome_existente_na_falsa_da_instancia_ja_existe() {
		evo.instancia("joao-vendas", "open", JID_DO_BOT);
		assertThatThrownBy(() -> cliente.criar("joao-vendas", "t")).isInstanceOf(InstanciaJaExiste.class);
	}

	@Test
	void ca07_5_criar_licenca_vem_antes_de_tudo_em_qualquer_parte_do_corpo() {
		for (String modo : new String[] { "licenca", "licenca200", "licenca500" }) {
			evo.falhar("create", modo);
			assertThatThrownBy(() -> cliente.criar("joao-vendas", "t")).isInstanceOf(ErroEvolution.Licenca.class);
		}
	}

	@ParameterizedTest
	@ValueSource(strings = { "500", "404", "derrubar", "timeout", "recusada" })
	void ca07_5_criar_com_outro_status_ou_queda_e_erro_da_evolution(String modo) {
		evo.falhar("create", modo);
		assertThatThrownBy(() -> cliente.criar("joao-vendas", "t")).isInstanceOf(ErroEvolution.class)
			.isNotInstanceOf(ErroEvolution.Licenca.class);
	}

	@ParameterizedTest
	@ValueSource(strings = { "nao_json", "vazio" })
	void ca07_5_criar_2xx_com_corpo_que_nao_e_json_devolve_qr_nulo_sem_erro(String modo) {
		evo.falhar("create", modo);
		assertThat(cliente.criar("joao-vendas", "t")).isNull();
		assertThat(evo.instancias()).containsKey("joao-vendas");
	}

	@Test
	void ca07_8_qr_devolve_connecting_com_o_qr_e_open_sem_qr() {
		evo.instancia("b", "close", null);
		var r = cliente.qr("b");
		assertThat(r.estado()).isEqualTo("connecting");
		assertThat(r.qr()).isEqualTo("data:image/png;base64," + EvolutionFalsa.qr(1));
		assertThat(evo.chamadas("connect").getFirst().metodo()).isEqualTo("GET");
		assertThat(evo.chamadas("connect").getFirst().caminho()).isEqualTo("/instance/connect/b");
		evo.instancia("c", "open", JID_DO_BOT);
		var aberta = cliente.qr("c");
		assertThat(aberta.estado()).isEqualTo("open");
		assertThat(aberta.qr()).isNull();
	}

	@Test
	void ca07_8_qr_sem_qr_na_resposta_devolve_connecting_com_qr_nulo() {
		evo.instancia("b", "close", null);
		evo.qrNoConnect(false);
		var r = cliente.qr("b");
		assertThat(r.estado()).isEqualTo("connecting");
		assertThat(r.qr()).isNull();
	}

	@Test
	void ca07_8_qr_404_da_instancia_inexistente_e_corpo_que_nao_e_objeto_da_erro() {
		assertThatThrownBy(() -> cliente.qr("nao-existe")).isInstanceOf(ErroEvolution.InstanciaInexistente.class);
		evo.instancia("b", "close", null);
		evo.falhar("connect", "inesperado");
		assertThatThrownBy(() -> cliente.qr("b")).isInstanceOf(ErroEvolution.class)
			.isNotInstanceOf(ErroEvolution.InstanciaInexistente.class);
		for (String modo : new String[] { "nao_json", "500", "licenca" }) {
			evo.falhar("connect", modo);
			assertThatThrownBy(() -> cliente.qr("b")).isInstanceOf(ErroEvolution.class);
		}
	}

	// port: test_ca35_7_instancias_da_evolution_so_devolve_name_ownerjid_e_status
	@Test
	void ca07_15_instancias_devolve_so_name_ownerJid_e_connectionStatus_sem_o_token() {
		evo.instancia("b", "open", JID_DO_BOT).token = "TOKENSEGREDO";
		evo.instancia("c", "close", null);
		var todas = cliente.instancias();
		assertThat(todas).hasSize(2);
		var b = todas.stream().filter(i -> i.name().equals("b")).findFirst().orElseThrow();
		assertThat(b.ownerJid()).isEqualTo(JID_DO_BOT);
		assertThat(b.connectionStatus()).isEqualTo("open");
		assertThat(b.toString()).doesNotContain("TOKENSEGREDO");
		var c = todas.stream().filter(i -> i.name().equals("c")).findFirst().orElseThrow();
		assertThat(c.ownerJid()).isNull();
		// sem filtro: o pedido nao leva instanceName
		assertThat(evo.chamadas("fetch").getFirst().consulta()).isNull();
	}

	// port: test_ca35_7_instancias_resposta_ruim_vira_erro_evolution
	@Test
	void ca07_15_instancias_resposta_ruim_da_erro_da_evolution() {
		for (String modo : new String[] { "inesperado", "nao_json", "500", "licenca", "vazio" }) {
			evo.falhar("fetch", modo);
			assertThatThrownBy(() -> cliente.instancias()).as(modo).isInstanceOf(ErroEvolution.class);
		}
	}

	@Test
	void ca07_21_nenhum_corpo_de_resposta_vai_para_o_log(CapturedOutput saida) {
		evo.falhar("create", "500");
		assertThatThrownBy(() -> cliente.criar("joao-vendas", "tok-a-nao-vazar")).isInstanceOf(ErroEvolution.class);
		evo.instancia("b", "close", null);
		evo.falhar("connect", "500");
		assertThatThrownBy(() -> cliente.qr("b")).isInstanceOf(ErroEvolution.class);
		evo.falhar("fetch", "500");
		assertThatThrownBy(() -> cliente.instancias()).isInstanceOf(ErroEvolution.class);
		assertThat(saida.getAll()).doesNotContain(EvolutionFalsa.HASH).doesNotContain(EvolutionFalsa.qr(999999))
			.doesNotContain("tok-a-nao-vazar").doesNotContain(EvolutionFalsa.CHAVE).doesNotContain("\"erro\"");
	}
}
