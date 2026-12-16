package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.base.teste.BaseDaCobranca;

/** Spec AS3, DAS3.2 (volta 2): o update do telefone antes do checkout roda sob a trava por cliente do {@code DadosNoAsaas} e relê a versão vigente sob ela. */
class TelefoneAntesDoCheckoutTest extends BaseDaCobranca {

	@Autowired
	private DadosNoAsaas dadosNoAsaas;

	@Test
	void o_envio_le_o_telefone_da_versao_vigente_na_hora_e_nao_o_da_leitura_antiga() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		comTelefone(c.clienteId(), "11911111111");
		String cliente = ASAAS.semearCliente("Clínica A Ltda", "11222333000181", "a@exemplo.com.br", "dr-cliente-" + c.clienteId());
		// a equipe salva uma versão nova depois da leitura do checkout e antes do envio: o telefone velho nunca sobrescreve o novo
		comTelefone(c.clienteId(), "11922222222");
		dadosNoAsaas.enviarTelefone(c.clienteId(), cliente);
		assertThat(ASAAS.cliente(cliente).get("mobilePhone")).isEqualTo("11922222222");
	}

	@Test
	void sem_telefone_valido_na_vigente_o_envio_recusa_com_422_e_nao_chama_o_asaas() {
		var c = clienteComConta("Clínica A", "a@exemplo.com.br");
		assinar(c.clienteId(), "2026-12-05");
		String cliente = ASAAS.semearCliente("Clínica A Ltda", "11222333000181", "a@exemplo.com.br", "dr-cliente-" + c.clienteId());
		var erro = org.junit.jupiter.api.Assertions.assertThrows(br.com.confirmia.assistente.base.erro.ErroHttp.class,
				() -> dadosNoAsaas.enviarTelefone(c.clienteId(), cliente));
		assertThat(erro.getMessage()).contains("telefone_obrigatorio");
		assertThat(ASAAS.pedidos()).isEmpty();
	}

	@Test
	void a_normalizacao_tira_mascara_e_55_e_so_aceita_10_ou_11_digitos() {
		assertThat(DadosNoAsaas.normalizarTelefone("+55 (11) 98765-4321")).isEqualTo("11987654321");
		assertThat(DadosNoAsaas.normalizarTelefone("551132654321")).isEqualTo("1132654321");
		assertThat(DadosNoAsaas.normalizarTelefone("5511987654321")).isEqualTo("11987654321");
		assertThat(DadosNoAsaas.normalizarTelefone("5532654321")).as("10 dígitos começando em 55 é DDD 55").isEqualTo("5532654321");
		assertThat(DadosNoAsaas.normalizarTelefone("abc")).isNull();
		var v = new java.util.HashMap<String, String>();
		v.put("responsavel_telefone", "987654321");
		assertThat(DadosNoAsaas.telefoneValido(v)).isNull();
		v.put("responsavel_telefone", "119876543210");
		assertThat(DadosNoAsaas.telefoneValido(v)).as("12 dígitos sem 55 não vale").isNull();
	}
}
