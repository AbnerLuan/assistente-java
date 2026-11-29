package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaAtivacao;

/**
 * Spec K1 (painel da equipe: cadastros e ficha): a lista de aprovados e a ficha do cadastro com quem aprovou e o próximo passo (CAK1.1 a CAK1.4), a ficha do cliente com a clínica,
 * o responsável e o mesmo próximo passo (CAK1.5), o aviso à equipe com o link da ficha e sem dado da pessoa (CAK1.6) e o isolamento (CAK1.7).
 */
@TestPropertySource(properties = "assistente.suporte.ativo=true")
class CadastrosEFichaK1Test extends BaseDaAtivacao {

	private Pendente aprovado(String email, String clinica) {
		var p = novoPendente(email);
		preencherEEnviar(p, clinica);
		var r = aprovar(p.clienteId());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return p;
	}

	private String nomeDoMembro() {
		return escalarNaCamada(String.class, "SELECT nome FROM equipe.membro WHERE id = 1");
	}

	@Test
	void cak1_1_aprovados_lista_os_dos_ultimos_7_dias_com_quem_aprovou_e_quando_e_so_eles() {
		var antigo = aprovado("antigo@clinica.com.br", "Clínica Antiga");
		relogio.avancar(Duration.ofDays(8));
		var recente = aprovado("recente@clinica.com.br", "Clínica Recente");
		var recusado = novoPendente("recusado@clinica.com.br");
		preencherEEnviar(recusado, "Clínica Recusada");
		assertThat(status(recusar(recusado.clienteId(), "fora do perfil"))).isEqualTo(200);
		var pendente = novoPendente("pendente@clinica.com.br");
		preencherEEnviar(pendente, "Clínica Pendente");

		var r = obter("/api/equipe/cadastros/aprovados", tokenDaEquipe());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var corpo = corpo(r);
		assertThat(corpo.propertyNames()).containsExactly("aprovados_na_semana", "cadastros");
		assertThat(corpo.get("cadastros")).as("só o aprovado há menos de 7 dias").hasSize(1);
		var item = corpo.get("cadastros").get(0);
		assertThat(item.get("id").asLong()).isEqualTo(recente.clienteId());
		assertThat(item.get("situacao").asString()).isEqualTo("ativo");
		assertThat(item.get("aprovado_por").asString()).isEqualTo(nomeDoMembro());
		assertThat(item.get("aprovado_em").asString()).isNotBlank();
		assertThat(item.get("formulario").get("resumo").get("nome_da_clinica").asString()).isEqualTo("Clínica Recente");
		// a conta do link é a mesma da fila
		assertThat(corpo.get("aprovados_na_semana").asInt()).isEqualTo(1);
		assertThat(corpo(obter("/api/equipe/cadastros", tokenDaEquipe())).get("aprovados_na_semana").asInt()).isEqualTo(1);
		assertThat(antigo.clienteId()).isNotEqualTo(recente.clienteId());
	}

	@Test
	void cak1_1_ordem_a_lista_vem_do_aprovado_mais_recente_ao_mais_antigo() {
		var primeiro = aprovado("primeiro@clinica.com.br", "Clínica Primeira");
		relogio.avancar(Duration.ofHours(3));
		var segundo = aprovado("segundo@clinica.com.br", "Clínica Segunda");
		var itens = corpo(obter("/api/equipe/cadastros/aprovados", tokenDaEquipe())).get("cadastros");
		assertThat(itens).hasSize(2);
		assertThat(itens.get(0).get("id").asLong()).isEqualTo(segundo.clienteId());
		assertThat(itens.get(1).get("id").asLong()).isEqualTo(primeiro.clienteId());
	}

	@Test
	void cak1_2_a_ficha_do_cadastro_diz_quem_aprovou_e_o_proximo_passo_some_com_o_modelo_aplicado() {
		var p = aprovado("ana@clinica.com.br", "Clínica Aurora");
		var ficha = corpo(obter("/api/equipe/cadastros/" + p.clienteId(), tokenDaEquipe()));
		assertThat(ficha.get("aprovado_por").asString()).isEqualTo(nomeDoMembro());
		assertThat(ficha.get("proximo_passo").asString()).isEqualTo("aplicar_modelo");

		// o modelo aplicado a um número do cliente (VE, D10): o passo está feito
		noCliente(p.clienteId(), j -> j.sql("INSERT INTO numero (id, instancia, apelido, telefone, status, status_em, criado_em) "
				+ "VALUES (501, 'inst-501', 'Recepcao', '5500000000501', 'conectado', now(), now())").update());
		noCliente(p.clienteId(),
				j -> j.sql(
						"INSERT INTO atendimento_config (numero_id, nicho, nicho_versao, nicho_aplicado_em, atualizado_em) VALUES (501, 'estetica', 1, now(), now())")
						.update());
		var depois = corpo(obter("/api/equipe/cadastros/" + p.clienteId(), tokenDaEquipe()));
		assertThat(depois.get("proximo_passo").isNull()).isTrue();
	}

	@Test
	void cak1_3_sem_aprovar_ou_recusado_nao_ha_proximo_passo_nem_aprovador() {
		var pendente = novoPendente("pendente@clinica.com.br");
		preencherEEnviar(pendente, "Clínica Pendente");
		var recusado = novoPendente("recusado@clinica.com.br");
		preencherEEnviar(recusado, "Clínica Recusada");
		assertThat(status(recusar(recusado.clienteId(), "fora do perfil"))).isEqualTo(200);
		for (var p : new Pendente[]{pendente, recusado}) {
			var ficha = corpo(obter("/api/equipe/cadastros/" + p.clienteId(), tokenDaEquipe()));
			assertThat(ficha.get("proximo_passo").isNull()).isTrue();
			assertThat(ficha.get("aprovado_por").isNull()).isTrue();
		}
	}

	@Test
	void cak1_5_a_ficha_do_cliente_traz_a_clinica_o_responsavel_e_o_proximo_passo() {
		var p = aprovado("ana@clinica.com.br", "Clínica Aurora");
		var r = obter("/api/equipe/suporte/clientes/" + p.clienteId(), tokenDaEquipe());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		var ficha = corpo(r);
		var cadastro = ficha.get("cadastro");
		assertThat(cadastro.get("clinica").asString()).isEqualTo("Clínica Aurora");
		assertThat(cadastro.get("responsavel").get("email").asString()).isEqualTo("ana@clinica.com.br");
		assertThat(cadastro.get("responsavel").get("nome").asString()).isNotBlank();
		assertThat(cadastro.get("responsavel").get("whatsapp").asString()).isEqualTo("5511912345678");
		assertThat(cadastro.get("formulario_estado").asString()).isEqualTo("enviado");
		assertThat(cadastro.get("aprovado_por").asString()).isEqualTo(nomeDoMembro());
		assertThat(ficha.get("proximo_passo").asString()).isEqualTo("aplicar_modelo");

		// o cliente da instalação não tem cadastro: sem bloco e sem passo
		var instalacao = corpo(obter("/api/equipe/suporte/clientes/1", tokenDaEquipe()));
		assertThat(instalacao.get("cadastro").isNull()).isTrue();
		assertThat(instalacao.get("proximo_passo").isNull()).isTrue();
	}

	@Test
	void cak1_6_o_aviso_a_equipe_leva_o_link_da_ficha_e_nenhum_dado_da_pessoa() {
		var p = novoPendente("ana.sensivel@clinica.com.br");
		carteiro.zerar();
		preencherEEnviar(p, "Clínica Aurora");
		var avisos = carteiro.enviados().stream().filter(e -> e.para().equals("equipe@exemplo.test")).toList();
		assertThat(avisos).hasSize(1);
		var aviso = avisos.getFirst();
		assertThat(aviso.assunto()).contains("Clínica Aurora");
		assertThat(aviso.texto()).contains("/admin/equipe/cadastros/" + p.clienteId());
		assertThat(aviso.html()).contains("/admin/equipe/cadastros/" + p.clienteId());
		for (String sensivel : new String[]{"ana.sensivel@clinica.com.br", "5511912345678", "(11) 91234-5678", "11222333000181", "11.222.333/0001-81"}) {
			assertThat(aviso.texto()).doesNotContain(sensivel);
			assertThat(aviso.html()).doesNotContain(sensivel);
		}
	}

	@Test
	void cak1_7_so_a_equipe_ve_a_lista_de_aprovados() {
		var p = aprovado("ana@clinica.com.br", "Clínica Aurora");
		var ativo = criarCliente("Clínica Ativa", "ativa@exemplo.com.br");
		liberarDaTrocaDeSenha(ativo);
		var acesso = enviar("POST", "/api/equipe/clientes/" + p.clienteId() + "/acesso", tokenDaEquipe(), json("modo", "ver", "motivo", "suporte do teste"));
		assertThat(status(acesso)).isEqualTo(201);
		for (String token : new String[]{tokenDoUsuarioNoCliente(ativo.usuarioId()), p.sessao(), corpo(acesso).get("token").asString()}) {
			var negado = obter("/api/equipe/cadastros/aprovados", token);
			assertThat(status(negado)).isEqualTo(403);
			assertThat(detalhe(negado)).isEqualTo("master");
		}
		assertThat(status(obter("/api/equipe/cadastros/aprovados", null))).isEqualTo(401);
	}
}
