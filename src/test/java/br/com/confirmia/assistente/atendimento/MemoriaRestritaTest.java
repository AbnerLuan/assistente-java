package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.atendimento.memoria.ExtratorDaMemoria;
import br.com.confirmia.assistente.atendimento.memoria.MemoriaDoContato;
import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/** CART.6 (spec RT): no número em teste (o A, id 2) a memória do contato só lê a conversa do telefone liberado. */
@TestPropertySource(properties = {"assistente.memoria-do-contato.ativo=true", "assistente.resposta-restrita.telefones=2:5542999990001"})
@Timeout(300)
class MemoriaRestritaTest extends BaseDaNuvem {

	@Autowired
	private MemoriaDoContato memoria;
	@Autowired
	private ExtratorDaMemoria extrator;

	@Override
	protected boolean anthropicPermitida() {
		return true;
	}

	private void conversaParada(String jid) {
		long c = semearConversa(numA, jid, "Ana", "ia");
		semearMensagem(c, "user", "Quero limpeza de pele.", "2026-10-16T13:50:00");
		jdbc.sql("UPDATE conversa SET ultima_mensagem_em = ? WHERE id = ?").params("2026-10-16T14:00:00", c).update();
	}

	@Test
	void cart6_so_a_conversa_do_telefone_liberado_vai_para_a_extracao() {
		assertThat(numA).isEqualTo(2);
		memoria.definirLembrar(numA, true);
		conversaParada(CLI2);
		assertThat(extrator.voltarEmCadaCliente()).as("fora da lista").isZero();
		assertThat(PonteDasFalsas.nuvemPedidos()).isEmpty();
		conversaParada(CLI);
		PonteDasFalsas.nuvemRoteiro(Nuvem.texto("{\"nome_preferido\":\"Ana\",\"sobre\":\"\",\"resumo\":\"Quer limpeza.\",\"fatos_novos\":[]}"));
		assertThat(extrator.voltarEmCadaCliente()).as("o liberado").isEqualTo(1);
	}
}
