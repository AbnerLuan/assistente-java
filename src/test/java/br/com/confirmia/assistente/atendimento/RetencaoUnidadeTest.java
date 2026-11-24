package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import tools.jackson.databind.JsonNode;

/**
 * CA12.2 (ler_dias) e CA12.19 (unidade): retencao.py. {@code ler_dias}, {@code segundos_ate_o_expurgo},
 * {@code _padrao_do_telefone} e {@code _citam_a_conversa}, com o oráculo do Python.
 */
@Timeout(60)
class RetencaoUnidadeTest extends BaseDoAtendimento {

	// port: test_spec08_retencao_titular.py::test_ca08_4_ler_dias_validos / test_ca08_4_ler_dias_invalidos
	@Test
	void ca12_2_ler_dias_igual_ao_python_com_o_nome_na_mensagem_e_nunca_o_valor() {
		var falhas = new ArrayList<String>();
		for (JsonNode l : OraculoDoPython.linhas("ler_dias")) {
			String valor = l.get(0).isNull() ? null : l.get(0).asString();
			JsonNode esperado = l.get(2);
			try {
				int obtido = retencao.lerDias("RETENCAO_X_DIAS", valor, l.get(1).asInt());
				if (esperado.has("erro") || esperado.get("ok").asInt() != obtido) {
					falhas.add(l + " veio " + obtido);
				}
			}
			catch (RuntimeException erro) {
				String msg = erro.getMessage();
				if (!esperado.has("erro") || !esperado.get("erro").asString().equals(msg)
						|| !"ErroConfiguracao".equals(erro.getClass().getSimpleName())) {
					falhas.add(l + " lançou " + erro.getClass().getSimpleName() + ": " + msg);
				}
				if (valor != null && valor.length() > 2 && msg != null && msg.contains(valor)) {
					falhas.add("a mensagem leva o valor lido: " + msg);
				}
			}
		}
		assertThat(falhas).isEmpty();
	}

	// port: test_spec08_retencao_titular.py::test_ca08_4_espera_ate_as_quatro
	@Test
	void ca12_19_segundos_ate_o_expurgo_igual_ao_python_e_as_quatro_em_ponto_vai_para_amanha() {
		var falhas = new ArrayList<String>();
		for (JsonNode l : OraculoDoPython.linhas("ate_expurgo")) {
			Object o = retencao.segundosAteOExpurgo(LocalDateTime.parse(l.get(0).asString()));
			double obtido = ((Number) o).doubleValue();
			if (Math.abs(obtido - l.get(1).asDouble()) > 1e-6) {
				falhas.add(l + " veio " + obtido);
			}
		}
		assertThat(falhas).isEmpty();
		assertThat(((Number) retencao.segundosAteOExpurgo(LocalDateTime.of(2026, 11, 20, 4, 0, 0))).doubleValue())
				.as("às 04:00:00 em ponto, o de amanhã").isEqualTo(86400.0);
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_apaga_o_fio_cujo_texto_tem_o_telefone_em_varios_formatos / _telefone_parecido_fica
	@Test
	void ca12_19_padrao_do_telefone_com_separadores_e_sem_digito_colado_igual_ao_python() {
		var falhas = new ArrayList<String>();
		for (JsonNode l : OraculoDoPython.linhas("padrao_telefone")) {
			boolean obtido = retencao.padraoDoTelefone(l.get(0).asString()).matcher(l.get(1).asString()).find();
			if (obtido != l.get(2).asBoolean()) {
				falhas.add(l + " veio " + obtido);
			}
		}
		assertThat(falhas).isEmpty();
	}

	// port: test_spec42_retencao_fios.py::test_ca42_17_fontes_json_malformado_ou_estranho_nao_derruba / _conversa_id_booleano
	@Test
	void ca12_19_citam_a_conversa_so_com_inteiro_json_nunca_true_nem_texto_e_nunca_derruba() {
		var falhas = new ArrayList<String>();
		for (JsonNode l : OraculoDoPython.linhas("citam")) {
			String fontes = l.get(0).isNull() ? null : l.get(0).asString();
			boolean obtido = retencao.citamAConversa(fontes, l.get(1).asLong());
			if (obtido != l.get(2).asBoolean()) {
				falhas.add((fontes == null ? "null" : fontes.substring(0, Math.min(60, fontes.length()))) + " veio " + obtido);
			}
		}
		assertThat(falhas).isEmpty();
	}
}
