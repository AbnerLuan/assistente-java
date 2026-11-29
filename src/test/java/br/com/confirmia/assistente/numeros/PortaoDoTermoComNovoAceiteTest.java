package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * CAW4.3 e CAW4.4 (spec W, W4), o portão do número quando a versão vigente (2) exige novo aceite: quem aceitou só a 1 e quem nunca aceitou recebem 409 aceite_pendente; quem aceitou a 2 conecta.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste",
		"assistente.conta.termos.manifesto=classpath:termos-w4-exige/manifesto.json"})
class PortaoDoTermoComNovoAceiteTest extends BaseDoPortaoDoTermo {

	@Test
	void caw4_4_quem_nunca_aceitou_recebe_409() {
		semearClienteB();
		var r = conectarComoB();
		assertThat(status(r)).as(texto(r)).isEqualTo(409);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("aceite_pendente");
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void caw4_3_aceitou_a_anterior_e_a_vigente_exige_novo_aceite_recebe_409() {
		semearClienteB("1");
		var r = conectarComoB();
		assertThat(status(r)).as(texto(r)).isEqualTo(409);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("aceite_pendente");
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void aceitou_a_vigente_conecta() {
		semearClienteB("1", "2");
		var r = conectarComoB();
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
	}
}
