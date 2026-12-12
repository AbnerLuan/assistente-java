package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import tools.jackson.databind.JsonNode;

/**
 * CA12.8 (normalizar_telefone e formas_do_telefone, comandos.py:27-48) e CA12.17 (formatar_telefone e motivo_para_equipe,
 * transferencia.py:135-145 e 31-41): valores gerados pelo Python (oráculo). Os beans são chamados por instância, estáticos ou
 * não.
 */
@Timeout(60)
class TelefonesEMotivosTest extends BaseDoAtendimento {

	// port: test_qa_spec06_comandos.py::test_qa_formatos_de_telefone_validos / test_qa_texto_hostil_mostra_ajuda_e_nao_muda_nada
	@Test
	void ca12_8_normalizar_telefone_igual_ao_python() {
		var falhas = new ArrayList<String>();
		for (JsonNode l : OraculoDoPython.linhas("telefone")) {
			String entrada = l.get(0).asString();
			String esperado = l.get(1).isNull() ? null : l.get(1).asString();
			String obtido;
			try {
				obtido = comandos.normalizarTelefone(entrada);
			}
			catch (RuntimeException erro) {
				obtido = "EXC:" + erro.getClass().getSimpleName();
			}
			if (!java.util.Objects.equals(esperado, obtido)) {
				falhas.add(l.get(0) + " -> esperado " + esperado + ", veio " + obtido);
			}
		}
		assertThat(falhas).isEmpty();
	}

	@Test
	void ca12_8_normalizar_telefone_o_mais_vale_depois_de_espacos_e_parenteses_e_oito_a_vinte_digitos() {
		assertThat(comandos.normalizarTelefone("(+1) 415 555 0100")).isEqualTo("14155550100");
		assertThat(comandos.normalizarTelefone("+55 (42) 99999-0001")).isEqualTo("5542999990001");
		assertThat(comandos.normalizarTelefone("1234567")).isNull();
		assertThat(comandos.normalizarTelefone("12345678")).isEqualTo("12345678");
		assertThat(comandos.normalizarTelefone("12345678901234567890")).isEqualTo("12345678901234567890");
		assertThat(comandos.normalizarTelefone("123456789012345678901")).isNull();
	}

	// port: test_spec06_ia_respondendo.py::test_formas_do_telefone_unidade
	@Test
	void ca12_8_formas_do_telefone_com_e_sem_o_nono_digito() {
		var falhas = new ArrayList<String>();
		for (JsonNode l : OraculoDoPython.linhas("formas")) {
			List<String> esperado = new ArrayList<>();
			l.get(1).forEach(n -> esperado.add(n.asString()));
			List<String> obtido = new ArrayList<>(comandos.formasDoTelefone(l.get(0).asString()));
			if (!esperado.equals(obtido)) {
				falhas.add(l.get(0) + " -> esperado " + esperado + ", veio " + obtido);
			}
		}
		assertThat(falhas).isEmpty();
	}

	// port: test_spec07_transferencia_alertas.py::test_formatar_telefone
	@Test
	void ca12_17_formatar_telefone_igual_ao_python() {
		var falhas = new ArrayList<String>();
		for (JsonNode l : OraculoDoPython.linhas("formatar")) {
			String jid = l.get(0).asString();
			String esperado = l.get(1).isNull() ? null : l.get(1).asString();
			String obtido;
			try {
				obtido = transferencias.formatarTelefone(jid);
			}
			catch (RuntimeException erro) {
				obtido = "EXC:" + erro.getClass().getSimpleName();
			}
			if (!java.util.Objects.equals(esperado, obtido)) {
				falhas.add(jid + " -> esperado " + esperado + ", veio " + obtido);
			}
		}
		assertThat(falhas).isEmpty();
	}

	// port: test_spec07_transferencia_alertas.py::test_motivo_para_equipe
	@Test
	void ca12_17_motivo_para_equipe_igual_ao_python() {
		var falhas = new ArrayList<String>();
		for (JsonNode l : OraculoDoPython.linhas("motivo_para_equipe")) {
			String motivo = l.get(0).isNull() ? null : l.get(0).asString();
			boolean automatica = l.get(1).asBoolean();
			String obtido = transferencias.motivoParaEquipe(motivo, automatica);
			// Vistoria X15 (CAX15.1): o rótulo de nao_associado trocou "colaborador ou cliente" por "contato" de propósito; o resto segue o Python.
			String esperado = l.get(2).asString().replace("colaborador ou cliente não associado", "contato não associado");
			if (!esperado.equals(obtido)) {
				falhas.add(l.get(0) + "/" + automatica + " -> esperado " + l.get(2) + ", veio " + obtido);
			}
		}
		assertThat(falhas).isEmpty();
	}

	@Test
	void ca12_17_a_origem_decide_nao_o_valor_motivo_igual_a_codigo_da_empresa_aparece_como_veio() {
		assertThat(transferencias.motivoParaEquipe("erro_ia", false)).isEqualTo("erro_ia");
		assertThat(transferencias.motivoParaEquipe("erro_ia", true)).isEqualTo("falhas seguidas do sistema da empresa");
		assertThat(transferencias.motivoParaEquipe(null, false)).isEqualTo("(sem motivo)");
	}
}
