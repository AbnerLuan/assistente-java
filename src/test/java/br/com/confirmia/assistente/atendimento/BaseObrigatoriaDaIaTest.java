package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Spec I, I4, CAI4.3 (D7): sem "Serviços e preços" na base a IA não responde (nenhum pedido sai, nada vai ao cliente); com a seção preenchida ela passa a responder. O marcador de
 * "a escrever" do modelo e outras seções preenchidas não bastam. Provedor falso, dados sintéticos.
 */
@Timeout(240)
class BaseObrigatoriaDaIaTest extends BaseDoAgendador {

	private void conversar(String texto) {
		cliente(texto);
		vencer(9);
	}

	@Test
	void cai43_sem_servicos_na_base_a_ia_nao_responde_e_com_servicos_responde() {
		empresa.responder("responder", Map.of("mensagens", List.of("Fazemos limpeza de pele por R$ 150.")));
		config(numA, "modo", "ia_primeiro", "ia_base", null);
		conversar("quanto custa a limpeza de pele?");
		rodarAgendador();
		assertThat(empresa.quantos()).isZero();
		assertThat(envios()).isEmpty();
		// outras seções não bastam
		config(numA, "ia_base", "## Perguntas frequentes\nA avaliação é gratuita?\n\n## Endereço e como chegar\nRua X");
		conversar("e a avaliação?");
		rodarAgendador();
		assertThat(empresa.quantos()).isZero();
		// o marcador do modelo ainda é "não escrito"
		config(numA, "ia_base", "## Serviços e preços (a partir de)\n- [A ESCREVER: procedimento 1]: a partir de R$ [valor]");
		conversar("tem horário?");
		rodarAgendador();
		assertThat(empresa.quantos()).isZero();
		// preenchendo, a IA passa a responder
		config(numA, "ia_base", BASE_COM_SERVICOS);
		conversar("quanto custa a limpeza de pele?");
		rodarAgendador();
		assertThat(empresa.quantos()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).containsExactly("Fazemos limpeza de pele por R$ 150.");
	}

	@Test
	void cau14a4_base_com_titulo_de_servicos_escrito_a_mao_segue_para_a_ia() {
		empresa.responder("responder", Map.of("mensagens", List.of("Fazemos limpeza de pele por R$ 150.")));
		config(numA, "modo", "ia_primeiro", "ia_base", "Clínica de estética.\n\n### Serviços\nLimpeza de pele: R$ 150");
		conversar("quanto custa a limpeza de pele?");
		rodarAgendador();
		assertThat(empresa.quantos()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).containsExactly("Fazemos limpeza de pele por R$ 150.");
	}

	@Test
	void a_sombra_nao_depende_da_base_ela_so_rascunha() {
		config(numA, "modo", "sombra", "ia_base", null);
		conversar("oi");
		rodarAgendador();
		assertThat(empresa.quantos()).isEqualTo(1);
	}
}
