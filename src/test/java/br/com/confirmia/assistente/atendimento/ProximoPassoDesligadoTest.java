package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;
import tools.jackson.databind.JsonNode;

/**
 * A fatia VP desligada (a chave {@code assistente.proximo-passo.ativo} vem {@code false}): o corpo ao provedor não tem {@code proximo_passo} (a
 * {@code CorpoDaIaDaRetomadaTest} confere o golden), o campo, se a IA o mandar, é ignorado, e nada é gravado em {@code proximo_passo}: a produção segue
 * idêntica.
 */
@Timeout(240)
class ProximoPassoDesligadoTest extends BaseDaNuvem {

	@Test
	void com_a_chave_desligada_o_corpo_ao_provedor_nao_tem_proximo_passo() {
		config(numA, "modo", "sombra");
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("x"));
		cicloCom("oi, quero ver meu pedido");
		JsonNode corpo = PonteDasFalsas.nuvemPedidos().getFirst().json();
		assertThat(corpo.toString()).doesNotContain("proximo_passo");
	}

	@Test
	void com_a_chave_desligada_o_resumo_e_ignorado_e_a_transferencia_e_a_de_sempre_sem_gravar_nada() {
		var resumo = new LinkedHashMap<String, Object>();
		resumo.put("nome", "Maria");
		resumo.put("procedimento", "limpeza de pele");
		resumo.put("preferencia_horario", "terça");
		var decisao = new LinkedHashMap<String, Object>();
		decisao.put("acao", "transferir");
		decisao.put("motivo", "pre_agendamento");
		decisao.put("proximo_passo", resumo);
		config(numA, "modo", "ia_primeiro", "grupo_interno_jid", GRUPO_INTERNO);
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(decisao));
		cicloCom("quero marcar uma limpeza de pele", "Maria");
		long c = conversaId(numA, CLI);
		assertThat(linhaDe(c).get("estado")).isEqualTo("humano");
		assertThat(jdbc.sql("SELECT count(*) FROM proximo_passo").query(Long.class).single()).isZero();
		assertThat(jdbc.sql("SELECT origem FROM atendimento_evento WHERE conversa_id = ? AND para = 'humano'").param(c).query(String.class).single())
				.as("transferência de sempre, pedida pela IA").isEqualTo("ia");
		String aviso = envios().stream().filter(e -> e.number().equals(GRUPO_INTERNO)).map(Enviado::text).findFirst().orElseThrow();
		assertThat(aviso).doesNotContain("Quer marcar").doesNotContain("Nome: ").doesNotContain("limpeza de pele\nNome");
	}
}
