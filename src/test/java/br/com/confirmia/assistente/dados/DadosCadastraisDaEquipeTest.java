package br.com.confirmia.assistente.dados;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaAtivacao;
import br.com.confirmia.assistente.base.teste.CepFalso;

/**
 * Spec D, D1, as rotas da equipe e a aprovação: CAD1.10 (a versão 1 da aprovação), a ficha com o histórico e os campos alterados, a gravação pela equipe (a versão leva o membro), 404 e
 * 422, e a repetição no Asaas com a chave desligada. Tudo sintético.
 */
class DadosCadastraisDaEquipeTest extends BaseDaAtivacao {

	static final CepFalso CEP = new CepFalso();

	@DynamicPropertySource
	static void cep(DynamicPropertyRegistry registro) {
		registro.add("assistente.cep.url", CEP::urlBase);
	}

	private String rota(long cliente) {
		return "/api/equipe/clientes/" + cliente + "/dados-cadastrais";
	}

	@Test
	void cad1_10_aprovar_um_cadastro_cria_a_versao_1_com_origem_aprovacao_do_que_o_formulario_trouxe() {
		var p = novoPendente("ana.souza@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		garantirOPlanoDaAprovacao();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.dados_cadastrais WHERE cliente_id = ?", p.clienteId())).as("antes da aprovação")
				.isZero();
		assertThat(status(aprovarNoPlano(p.clienteId(), PLANO_DA_APROVACAO))).isEqualTo(200);
		var linhas = linhasNaCamada("SELECT * FROM equipe.dados_cadastrais WHERE cliente_id = ?", p.clienteId());
		assertThat(linhas).hasSize(1);
		assertThat(linhas.getFirst()).containsEntry("versao", 1).containsEntry("origem", "aprovacao").containsEntry("alterado_por_tipo", "equipe")
				.containsEntry("alterado_por_id", 1L).containsEntry("tipo_pessoa", "juridica").containsEntry("nome_do_negocio", "Clínica Aurora")
				.containsEntry("nome_legal", "Clínica Aurora Estética Ltda").containsEntry("documento", "11222333000181")
				.containsEntry("cidade", "Cidade de Teste")
				.containsEntry("responsavel_nome", "Dra. Ana").containsEntry("responsavel_email", "ana.souza@clinica.com.br")
				.containsEntry("email_fiscal", "ana.souza@clinica.com.br");
		// a conta de cobrança não muda de fonte
		assertThat(linhasNaCamada("SELECT razao_social, documento FROM equipe.conta WHERE cliente_id = ?", p.clienteId()).getFirst())
				.containsEntry("razao_social", "Clínica Aurora Estética Ltda").containsEntry("documento", "11222333000181");
		// recusar não cria versão
		var q = novoPendente("bia@clinica.com.br");
		preencherEEnviar(q, "Clínica Boreal");
		assertThat(status(recusar(q.clienteId(), "motivo de teste"))).isEqualTo(200);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.dados_cadastrais WHERE cliente_id = ?", q.clienteId())).isZero();
	}

	@Test
	void a_aprovacao_preenche_so_o_que_esta_vazio_e_nao_apaga_o_que_o_cliente_pendente_salvou() {
		var p = novoPendente("ana.souza@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		var salvo = enviar("PUT", "/api/conta/dados-cadastrais", p.sessao(),
				json("responsavel_telefone", "11911110001", "cep", "01001000", "nome_do_negocio", "Nome do Cliente"));
		assertThat(status(salvo)).as(texto(salvo)).isEqualTo(200);
		garantirOPlanoDaAprovacao();
		assertThat(status(aprovarNoPlano(p.clienteId(), PLANO_DA_APROVACAO))).isEqualTo(200);
		var linhas = linhasNaCamada("SELECT * FROM equipe.dados_cadastrais WHERE cliente_id = ? ORDER BY versao", p.clienteId());
		assertThat(linhas).hasSize(2);
		assertThat(linhas.get(1)).containsEntry("origem", "aprovacao").containsEntry("responsavel_telefone", "11911110001").containsEntry("cep", "01001000")
				.containsEntry("nome_do_negocio", "Nome do Cliente").as("o que estava vazio vem do formulário")
				.containsEntry("nome_legal", "Clínica Aurora Estética Ltda")
				.containsEntry("documento", "11222333000181").containsEntry("responsavel_nome", "Dra. Ana");
		assertThat(linhasNaCamada("SELECT razao_social, documento FROM equipe.conta WHERE cliente_id = ?", p.clienteId()).getFirst())
				.containsEntry("razao_social", "Clínica Aurora Estética Ltda").containsEntry("documento", "11222333000181");
	}

	@Test
	void a_aprovacao_trata_tipo_e_documento_como_par_e_o_segundo_usuario_do_pendente_nao_salva() {
		// CPF salvo pelo cliente + CNPJ no formulário: fica o par do cliente (CPF, física)
		var a = novoPendente("par.a@clinica.com.br");
		preencherEEnviar(a, "Clínica Par A");
		assertThat(status(enviar("PUT", "/api/conta/dados-cadastrais", a.sessao(), json("tipo_pessoa", "fisica", "documento", "52998224725")))).isEqualTo(200);
		// o segundo usuário do cliente pendente não é o responsável
		br.com.confirmia.assistente.base.teste.PostgresDeTeste.compartilhado().semearComoDono(a.clienteId(),
				"INSERT INTO painel_usuario (tenant_id, login, nome, senha_hash, ativo, trocar_senha, criado_em, atualizado_em) VALUES (" + a.clienteId()
						+ ", 'segundo@clinica.com.br', 'Segundo', 'scrypt$16384$8$1$AQIDBAUGBwgJCgsMDQ4PEA==$YhHCjuDqrsFWqvK5aBStudLELmXFQGmaTuEiEhOXfpA=', TRUE, FALSE, '2026-01-01', '2026-01-01')");
		long segundo = escalarNoCliente(a.clienteId(), Long.class, "SELECT id FROM painel_usuario WHERE login = 'segundo@clinica.com.br'");
		var negado = enviar("PUT", "/api/conta/dados-cadastrais", tokenDoUsuarioNoCliente(segundo), json("cidade", "X"));
		assertThat(status(negado)).isEqualTo(403);
		assertThat(detalhe(negado)).isEqualTo("responsavel");
		garantirOPlanoDaAprovacao();
		assertThat(status(aprovarNoPlano(a.clienteId(), PLANO_DA_APROVACAO))).isEqualTo(200);
		assertThat(linhasNaCamada("SELECT tipo_pessoa, documento FROM equipe.dados_cadastrais WHERE cliente_id = ? ORDER BY versao DESC LIMIT 1", a.clienteId())
				.getFirst())
				.containsEntry("tipo_pessoa", "fisica").containsEntry("documento", "52998224725");
		// tipo física sem documento + CNPJ no formulário: vale o par do formulário (CNPJ, jurídica)
		var b = novoPendente("par.b@clinica.com.br");
		preencherEEnviar(b, "Clínica Par B");
		assertThat(status(enviar("PUT", "/api/conta/dados-cadastrais", b.sessao(), json("tipo_pessoa", "fisica")))).isEqualTo(200);
		assertThat(status(aprovarNoPlano(b.clienteId(), PLANO_DA_APROVACAO))).isEqualTo(200);
		assertThat(linhasNaCamada("SELECT tipo_pessoa, documento FROM equipe.dados_cadastrais WHERE cliente_id = ? ORDER BY versao DESC LIMIT 1", b.clienteId())
				.getFirst())
				.containsEntry("tipo_pessoa", "juridica").containsEntry("documento", "11222333000181");
	}

	@Test
	void a_equipe_le_a_vigente_com_o_historico_e_os_campos_alterados_e_grava_com_o_membro() {
		var c = criarCliente("Clínica A", "a@exemplo.com.br");
		var vazia = enviar("GET", rota(c.clienteId()), tokenDaEquipe(), (String) null);
		assertThat(status(vazia)).as(texto(vazia)).isEqualTo(200);
		assertThat(corpo(vazia).get("historico")).isEmpty();
		assertThat(corpo(vazia).get("asaas").get("ligado").asBoolean()).isFalse();
		assertThat(status(enviar("PUT", rota(c.clienteId()), tokenDaEquipe(), json("cidade", "Cidade A", "responsavel_telefone", "11911110001"))))
				.isEqualTo(200);
		var r = enviar("PUT", rota(c.clienteId()), tokenDaEquipe(), json("cidade", "Cidade B"));
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("versao").asInt()).isEqualTo(2);
		var ficha = corpo(enviar("GET", rota(c.clienteId()), tokenDaEquipe(), (String) null));
		var historico = ficha.get("historico");
		assertThat(historico).hasSize(2);
		assertThat(historico.get(0).get("versao").asInt()).as("a mais nova primeiro").isEqualTo(2);
		assertThat(historico.get(0).get("campos_alterados").valueStream().map(n -> n.asString()).toList()).containsExactly("cidade");
		assertThat(historico.get(0).get("alterado_por_tipo").asString()).isEqualTo("equipe");
		assertThat(historico.get(0).get("alterado_por_id").asLong()).isEqualTo(1);
		assertThat(historico.get(0).get("alterado_por_login").isNull()).isFalse();
		assertThat(historico.get(0).get("origem").asString()).isEqualTo("equipe");
		assertThat(historico.get(0).get("dados").get("cidade").asString()).isEqualTo("Cidade B");
		assertThat(historico.get(1).get("campos_alterados").valueStream().map(n -> n.asString()).toList()).containsExactlyInAnyOrder("cidade",
				"responsavel_telefone");
		assertThat(historico.get(1).get("dados").get("cidade").asString()).as("a anterior segue igual").isEqualTo("Cidade A");
		assertThat(ficha.get("dados").get("cidade").asString()).isEqualTo("Cidade B");
		assertThat(ficha.get("faltando")).isNotEmpty();
	}

	@Test
	void cliente_inexistente_e_404_dado_invalido_e_422_e_o_asaas_desligado_e_404() {
		assertThat(status(enviar("GET", rota(99_999), tokenDaEquipe(), (String) null))).isEqualTo(404);
		assertThat(status(enviar("PUT", rota(99_999), tokenDaEquipe(), json("cidade", "X")))).isEqualTo(404);
		var c = criarCliente("Clínica A", "a@exemplo.com.br");
		var invalido = enviar("PUT", rota(c.clienteId()), tokenDaEquipe(), json("documento", "52998224726"));
		assertThat(status(invalido)).isEqualTo(422);
		assertThat(corpo(invalido).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"documento\"]");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.dados_cadastrais WHERE cliente_id = ?", c.clienteId())).isZero();
		assertThat(status(enviar("POST", rota(c.clienteId()) + "/asaas", tokenDaEquipe(), (String) null))).isEqualTo(404);
		assertThat(status(enviar("GET", rota(c.clienteId()), null, (String) null))).isEqualTo(401);
	}

	@Test
	void a_busca_de_cep_da_equipe_responde_como_a_do_cliente() {
		var r = enviar("GET", "/api/equipe/cep/01001000", tokenDaEquipe(), (String) null);
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("estado").asString()).isEqualTo("achado");
		assertThat(texto(enviar("GET", "/api/equipe/cep/99999999", tokenDaEquipe(), (String) null))).isEqualTo("{\"estado\":\"nao_encontrado\"}");
	}
}
