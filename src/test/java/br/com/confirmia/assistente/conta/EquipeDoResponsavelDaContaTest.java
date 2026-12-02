package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaConta;
import br.com.confirmia.assistente.base.teste.BaseDoCadastro;
import br.com.confirmia.assistente.base.teste.CarteiroFalso;

/**
 * Spec P, P4, D16: o responsável de um cliente criado pela equipe (C1) já nasce com {@code cliente_equipe} editar (o padrão {@code assistente.conta.permissoes-do-responsavel}), e com isso convida
 * uma pessoa da recepção pela rota nova (por e-mail, spec E), sem funções técnicas.
 */
@TestPropertySource(properties = {"assistente.painel-cliente.ativo=true", "assistente.email.segundo-plano=false"})
@Import(BaseDoCadastro.ConfigDoCarteiro.class)
class EquipeDoResponsavelDaContaTest extends BaseDaConta {

	@Autowired
	private CarteiroFalso carteiro;

	@BeforeEach
	void zerarOCarteiro() {
		carteiro.zerar();
	}

	@Test
	void d16_o_responsavel_novo_tem_cliente_equipe_editar_e_nenhuma_funcao_tecnica() {
		var c = criarCliente("Clínica Sintética", "dona@clinica-sintetica.example.com");
		String funcoes = escalarNoCliente(c.clienteId(), String.class,
				"SELECT string_agg(funcao || ':' || nivel, ',' ORDER BY funcao) FROM painel_permissao WHERE usuario_id = ?", c.usuarioId());
		assertThat(funcoes).contains("cliente_equipe:editar", "cliente_config:editar", "atendimento_exclusao:editar", "agenda:editar")
				.doesNotContain("atendimento_config", "atendimento_sombra", "logs", "atendimento_envio_massa");
	}

	@Test
	void d16_o_responsavel_novo_convida_a_recepcao_por_email_e_a_pessoa_entra_pelo_link() {
		var c = criarCliente("Clínica Sintética", "dona@clinica-sintetica.example.com");
		liberarDaTrocaDeSenha(c);
		String token = tokenDoUsuarioNoCliente(c.usuarioId());
		var r = enviar("POST", "/api/cliente/usuarios", token, "{\"nome\":\"Rita\",\"email\":\"rita@clinica-sintetica.example.com\",\"perfil\":\"recepcao\"}");
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(carteiro.enviados()).hasSize(1);
		long id = Long
				.parseLong(escalarNoCliente(c.clienteId(), String.class, "SELECT id FROM painel_usuario WHERE login = 'rita@clinica-sintetica.example.com'"));
		assertThat(
				escalarNoCliente(c.clienteId(), String.class, "SELECT string_agg(funcao, ',' ORDER BY funcao) FROM painel_permissao WHERE usuario_id = ?", id))
				.isEqualTo("agenda,atendimento_bloqueios,atendimento_conversas,atendimento_envio,atendimento_fila,atendimento_indicadores");
		var lista = obter("/api/cliente/usuarios", token);
		assertThat(status(lista)).isEqualTo(200);
		assertThat(corpo(lista).size()).isEqualTo(2);
	}
}
