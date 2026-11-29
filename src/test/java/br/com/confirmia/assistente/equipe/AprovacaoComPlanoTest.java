package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaAtivacao;

/**
 * Spec B: aprovar o cadastro exige o plano e cria a assinatura em teste de 30 dias pelo mesmo caminho do "Criar assinatura" (CAB.1 a CAB.5, CAB.7, CAB.8): sem Asaas ligado, a assinatura nasce
 * sem ligação; plano ausente, inexistente, inativo ou sem preço dá 422 com loc do plano e nada é aprovado; quem já tem assinatura não ganha outra.
 */
class AprovacaoComPlanoTest extends BaseDaAtivacao {

	private Pendente pendenteComFormulario() {
		var p = novoPendente("ana@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		garantirOPlanoDaAprovacao();
		return p;
	}

	private void naoAprovou(Pendente p) {
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("pendente");
		assertThat(escalarNaCamada(Boolean.class, "SELECT aprovado_em IS NULL FROM equipe.ativacao WHERE cliente_id = ?", p.clienteId())).isTrue();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.assinatura WHERE cliente_id = ?", p.clienteId())).isZero();
	}

	@Test
	void cab1_aprovar_com_plano_cria_a_assinatura_em_teste_de_30_dias_e_o_cliente_a_ve() {
		var p = pendenteComFormulario();
		var r = aprovarNoPlano(p.clienteId(), PLANO_DA_APROVACAO);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("ativo");

		var a = linhasNaCamada("SELECT a.estado, a.periodicidade, a.asaas_assinatura_id, a.teste_ate::date AS teste_ate, p.codigo "
				+ "FROM equipe.assinatura a JOIN equipe.plano p ON p.id = a.plano_id WHERE a.cliente_id = ?", p.clienteId());
		assertThat(a).hasSize(1);
		assertThat(a.getFirst()).containsEntry("estado", "teste").containsEntry("periodicidade", "mensal").containsEntry("codigo", PLANO_DA_APROVACAO)
				.containsEntry("asaas_assinatura_id", null);
		// o 30º dia contando o de hoje (a W3 mostra "dia X de 30")
		LocalDate hoje = LocalDate.now(relogio);
		assertThat(String.valueOf(a.getFirst().get("teste_ate"))).isEqualTo(hoje.plusDays(29).toString());
		var evento = linhasNaCamada("SELECT acao, origem, motivo FROM equipe.evento_da_assinatura WHERE cliente_id = ? AND acao = 'criacao'", p.clienteId());
		assertThat(evento).hasSize(1);
		assertThat((String) evento.getFirst().get("motivo")).contains("aprovação do cadastro").contains(PLANO_DA_APROVACAO);

		// do lado do cliente: a tela Plano lê estado teste e o fim do teste
		var conta = corpo(obter("/api/conta/cobranca", p.sessao()));
		assertThat(conta.get("estado").asString()).isEqualTo("teste");
		assertThat(conta.get("teste_ate").asString()).isEqualTo(hoje.plusDays(29).toString());
		assertThat(conta.get("plano").asString()).isEqualTo("Essencial de teste");
	}

	@Test
	void cab2_sem_corpo_sem_plano_ou_com_campo_a_mais_da_422_com_loc_e_nada_e_aprovado() {
		var p = pendenteComFormulario();
		var url = "/api/equipe/cadastros/" + p.clienteId() + "/aprovar";
		var semCorpo = enviar("POST", url, tokenDaEquipe(), (String) null);
		assertThat(status(semCorpo)).isEqualTo(422);
		assertThat(corpo(semCorpo).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\"]");
		var semPlano = enviar("POST", url, tokenDaEquipe(), "{}");
		assertThat(status(semPlano)).isEqualTo(422);
		assertThat(corpo(semPlano).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"plano\"]");
		assertThat(status(enviar("POST", url, tokenDaEquipe(), json("plano", "")))).isEqualTo(422);
		assertThat(status(enviar("POST", url, tokenDaEquipe(), "{\"plano\": 7}"))).isEqualTo(422);
		assertThat(status(enviar("POST", url, tokenDaEquipe(), json("plano", PLANO_DA_APROVACAO, "extra", "x")))).isEqualTo(422);
		naoAprovou(p);
	}

	@Test
	void cab3_plano_inexistente_inativo_ou_sem_preco_da_422_no_plano_e_nada_e_aprovado() {
		var p = pendenteComFormulario();
		naCamada(j -> j.sql("INSERT INTO equipe.plano (codigo, nome, ativo) VALUES ('inativo-b', 'Inativo', false), ('sem-preco-b', 'Sem preço', true)")
				.update());
		for (String[] caso : new String[][]{{"nao-existe", "plano_inexistente"}, {"inativo-b", "plano_inativo"}, {"sem-preco-b", "plano_sem_preco"}}) {
			String codigo = caso[0];
			var r = aprovarNoPlano(p.clienteId(), codigo);
			assertThat(status(r)).as(codigo + ": " + texto(r)).isEqualTo(422);
			var item = corpo(r).get("detail").get(0);
			assertThat(item.get("loc").toString()).isEqualTo("[\"body\",\"plano\"]");
			assertThat(item.get("msg").asString()).isEqualTo(caso[1]);
			naoAprovou(p);
		}
		// e com um plano bom a mesma ficha aprova
		assertThat(status(aprovarNoPlano(p.clienteId(), PLANO_DA_APROVACAO))).isEqualTo(200);
	}

	@Test
	void cab5_quem_ja_tem_assinatura_viva_nao_ganha_outra_na_aprovacao() {
		var p = pendenteComFormulario();
		var criada = enviar("POST", "/api/equipe/clientes/" + p.clienteId() + "/assinatura", tokenDaEquipe(),
				json("plano", PLANO_DA_APROVACAO, "periodicidade", "mensal", "teste_ate", LocalDate.now(relogio).plusDays(10).toString()));
		assertThat(status(criada)).as(texto(criada)).isEqualTo(201);
		var r = aprovar(p.clienteId());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("ativo");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.assinatura WHERE cliente_id = ?", p.clienteId())).isEqualTo(1L);
		// a que já existia fica como estava (teste até o dia combinado, não o de 30 dias)
		assertThat(escalarNaCamada(String.class, "SELECT teste_ate::date::text FROM equipe.assinatura WHERE cliente_id = ?", p.clienteId()))
				.isEqualTo(LocalDate.now(relogio).plusDays(10).toString());
	}

	@Test
	void cab4_so_a_equipe_aprova_o_usuario_do_cliente_leva_403_e_nada_muda() {
		var p = pendenteComFormulario();
		var r = enviar("POST", "/api/equipe/cadastros/" + p.clienteId() + "/aprovar", p.sessao(), json("plano", PLANO_DA_APROVACAO));
		assertThat(status(r)).isEqualTo(403);
		naoAprovou(p);
	}
}
