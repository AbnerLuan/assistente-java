package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import br.com.confirmia.assistente.canal.CanaisComRoteiro;
import br.com.confirmia.assistente.base.whatsapp.Envio;

/**
 * CA16.12 (conexao que nao abriu e excecao inesperada do canal), os 4 casos da D17 em que a EvolutionFalsa nao basta: com uma URL so, a
 * falsa nao consegue recusar a conexao do sendText e aceitar a do whatsappNumbers. Usa o {@link CanaisComRoteiro}: um {@code @Primary}
 * so de teste que delega ao canal real e devolve o {@code Envio} roteirizado no enviarTexto. Continua sem rede fora do loopback.
 * Portados de test_ca26_10_falha_de_conexao_*, conexao_falha_duas_vezes_*, excecao_inesperada_* e test_ca26_13_logs_*.
 */
@Import(CanaisComRoteiro.Config.class)
class ConexaoQueNaoAbreTest extends BaseDoEnvioEmMassa {

	@Autowired
	CanaisComRoteiro canais;

	@BeforeEach
	void zerarRoteiro() {
		canais.zerar();
	}

	private void naoAbre(int vezes) {
		for (int i = 0; i < vezes; i++) {
			canais.roteiro.add(new Envio(false, null));
		}
	}

	@Test
	void ca16_12_conexao_que_nao_abriu_volta_a_pendente_ate_3_tentativas_e_depois_falhou() { // port: test_ca26_10_falha_de_conexao_volta_a_pendente_...
		naoAbre(3);
		long id = novoLote("numeros", tels(1, 2));
		ciclo();
		var i = itens(id).get(0);
		assertThat(i.get("estado")).isEqualTo("pendente");
		assertThat(l(i.get("tentativas"))).isEqualTo(1);
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo(agoraMais(60));
		assertThat(l(lote(id).get("falhas_seguidas"))).isZero();
		em(60);
		assertThat(itens(id).get(0).get("estado")).isEqualTo("pendente");
		assertThat(l(itens(id).get(0).get("tentativas"))).isEqualTo(2);
		em(60);
		i = itens(id).get(0);
		assertThat(i.get("estado")).isEqualTo("falhou");
		assertThat(i.get("motivo")).isEqualTo("tentativas");
		assertThat(l(i.get("tentativas"))).isEqualTo(3);
		assertThat(l(lote(id).get("falhas_seguidas"))).isEqualTo(1);
		assertThat(canais.interceptados).hasSize(3);
		em(300);
		assertThat(estados(id)).containsExactly("falhou", "enviado");
		assertThat(enviados()).as("o falhou nunca e reenviado; so o 2o saiu").containsExactly(tel(2));
	}

	@Test
	void ca16_12_conexao_falha_duas_vezes_e_depois_envia_um_envio_so() { // port: test_ca26_10_conexao_falha_duas_vezes_e_depois_envia
		naoAbre(2);
		long id = novoLote("numeros", List.of(tel(1)));
		for (int n = 0; n < 4; n++) {
			em(61);
		}
		var i = itens(id).get(0);
		assertThat(i.get("estado")).isEqualTo("enviado");
		assertThat(l(i.get("tentativas"))).isEqualTo(3);
		assertThat(l(lote(id).get("falhas_seguidas"))).isZero();
		assertThat(mensagensDaConversa(conversaDoPar(numA, tel(1)))).hasSize(1);
		assertThat(enviados()).containsExactly(tel(1));
	}

	@Test
	void ca16_12_excecao_inesperada_do_canal_vira_incerto_interrompido_e_o_laco_segue_para_os_outros_lotes() { // port: test_ca26_10_excecao_inesperada_...
		canais.roteiro.add(new IllegalStateException("explodiu com " + TEXTO + " e token tk-falso-16 para " + tel(1)));
		long a = novoLote("numeros", tels(1, 2));
		long b = novoLote("numero_id", numB, "numeros", tels(1, 2));
		ciclo();
		var estadosA = estados(a);
		var estadosB = estados(b);
		boolean quebrouEmA = estadosA.get(0).equals("incerto");
		long quebrado = quebrouEmA ? a : b;
		long outro = quebrouEmA ? b : a;
		assertThat(itens(quebrado).get(0).get("estado")).isEqualTo("incerto");
		assertThat(itens(quebrado).get(0).get("motivo")).isEqualTo("interrompido");
		assertThat(itens(quebrado).get(0).get("enviado_em")).isNotNull();
		assertThat(estados(outro).get(0)).as("o outro lote do mesmo ciclo nao foi afetado").isEqualTo("enviado");
		assertThat(log.tem("ERROR", "Envio em massa: falha inesperada no lote " + quebrado)).as(log.tudo()).isTrue();
		assertThat(locks.quantos()).isZero();
		assertThat(travas.quantas()).isZero();
		for (int n = 0; n < 3; n++) {
			em(300);
		}
		assertThat(estados(quebrado)).containsExactly("incerto", "enviado");
		assertThat(estadosA.size() + estadosB.size()).isEqualTo(4);
		// nada sensivel no log: nem o texto, nem o telefone, nem o token da mensagem da excecao (D16)
		assertThat(log.tudo()).doesNotContain(TEXTO).doesNotContain("tk-falso-16").doesNotContain(tel(1)).doesNotContain(tel(2));
	}

	@Test
	void ca16_12_o_lote_com_a_excecao_espera_60_s_antes_de_tentar_o_proximo() {
		canais.roteiro.add(new IllegalStateException("boom"));
		long id = novoLote("numeros", tels(1, 2));
		ciclo();
		assertThat(lote(id).get("proximo_envio_em")).isEqualTo(agoraMais(60));
		assertThat(l(lote(id).get("falhas_seguidas"))).isEqualTo(1);
		em(59);
		assertThat(estados(id)).containsExactly("incerto", "pendente");
		em(1);
		assertThat(estados(id)).containsExactly("incerto", "enviado");
	}
}
