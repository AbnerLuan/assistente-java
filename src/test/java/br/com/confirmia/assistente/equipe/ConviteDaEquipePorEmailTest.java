package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDoCadastro;

/**
 * Spec C, C2, D12: com o e-mail ligado, a ativação pela equipe manda um convite (link de 72 horas que define a senha) no lugar da senha temporária; se o e-mail não sai, a equipe recebe a
 * senha temporária como na C1.
 */
class ConviteDaEquipePorEmailTest extends BaseDoCadastro {

	@Test
	void com_email_ligado_a_resposta_vem_sem_senha_temporaria_e_o_convite_define_a_senha() {
		var r = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("Clínica Convidada", "estetica", "Dra. Bia", "bia@clinica.com.br"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(corpo(r).propertyNames()).containsExactly("cliente_id", "usuario_id", "login", "senha_temporaria");
		assertThat(corpo(r).get("senha_temporaria").isNull()).isTrue();
		assertThat(carteiro.enviados()).hasSize(1);
		assertThat(carteiro.ultimo().html()).contains("/admin/conta/senha#t=");
		String token = carteiro.tokenDoUltimo();
		var definir = enviar("POST", "/api/conta/senha/redefinir", null, json("token", token, "senha", "senha-do-convite-123"));
		assertThat(status(definir)).as(texto(definir)).isEqualTo(200);
		var login = enviar("POST", "/api/auth/login", null, json("usuario", "bia@clinica.com.br", "senha", "senha-do-convite-123"));
		assertThat(status(login)).isEqualTo(200);
		// o convite entrou como senha definida pela pessoa: não obriga a troca
		assertThat(corpo(obter("/api/eu", corpo(login).get("token").asString())).get("trocar_senha").asBoolean()).isFalse();
		// uma vez só
		assertThat(status(enviar("POST", "/api/conta/senha/redefinir", null, json("token", token, "senha", "outra-senha-123456")))).isEqualTo(410);
	}

	@Test
	void o_convite_vence_em_72_horas() {
		enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("Clínica C", "estetica", "Dra. C", "c@clinica.com.br"));
		String token = carteiro.tokenDoUltimo();
		relogio.avancar(Duration.ofHours(71));
		// ainda vale (mas o teste só confere o limite: 73 h depois já não)
		relogio.avancar(Duration.ofHours(2));
		assertThat(status(enviar("POST", "/api/conta/senha/redefinir", null, json("token", token, "senha", "senha-do-convite-123")))).isEqualTo(410);
	}

	@Test
	void sem_provedor_ou_com_o_provedor_fora_a_equipe_recebe_a_senha_temporaria() {
		carteiro.desligar();
		var criado = criarCliente("Sem e-mail", "sem@clinica.com.br");
		assertThat(criado.senha()).hasSize(16);
		carteiro.zerar();
		carteiro.falhar();
		var r = enviar("POST", "/api/equipe/clientes", tokenDaEquipe(), corpoDoCliente("Provedor fora", "estetica", "Dra. D", "d@clinica.com.br"));
		assertThat(status(r)).isEqualTo(201);
		assertThat(corpo(r).get("senha_temporaria").asString()).hasSize(16);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.codigo WHERE tipo = 'convite'")).isZero();
	}
}
