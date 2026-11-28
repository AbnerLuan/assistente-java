package br.com.confirmia.assistente.cliente;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** CAP.11: sem provedor de IA configurado, o PUT do cliente que liga a IA recebe um 422 neutro, sem a palavra "nuvem" nem "endpoint", e nada é gravado. */
@TestPropertySource(properties = "assistente.painel-cliente.ativo=true")
class AtendimentoDoClienteSemProvedorTest extends BaseDoPainelDoCliente {

	@Test
	void cap11_422_de_ia_sem_provedor_e_neutro_e_desligar_continua_possivel() {
		String token = usuarioDoCliente(2, USUARIO_DE_B, "bia.b", Map.of("cliente_config", "editar"));
		numeroDoCliente(2, 201, "atend-c2-1", "conectado");
		PostgresDeTeste.compartilhado().semearComoDono(2, "UPDATE atendimento_config SET modo = 'desligado' WHERE numero_id = 201");
		for (String modo : List.of("ia_primeiro", "humano_primeiro", "so_fora_do_horario")) {
			var r = pedirFora("PUT", "/api/cliente/atendimento/201", token, "{\"como_responde\":\"" + modo + "\",\"instrucoes\":\"nao grava\"}");
			assertThat(status(r)).as(modo + " " + texto(r)).isEqualTo(422);
			assertThat(texto(r).toLowerCase()).doesNotContain("nuvem").doesNotContain("endpoint").doesNotContain("anthropic").doesNotContain("provedor");
		}
		assertThat(comoSuperusuario("SELECT modo || '/' || coalesce(ia_instrucoes, '') FROM atendimento_config WHERE numero_id = 201")).isEqualTo("desligado/");
		assertThat(status(pedirFora("PUT", "/api/cliente/atendimento/201", token, "{\"como_responde\":\"desligado\"}"))).isEqualTo(200);
	}
}
