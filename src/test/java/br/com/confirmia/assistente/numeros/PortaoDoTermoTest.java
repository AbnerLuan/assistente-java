package br.com.confirmia.assistente.numeros;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

/**
 * CAW4.2 e CAW4.4 (spec W, W4), o portão do número com o manifesto de verdade (versão 2 sem novo aceite exigido): quem nunca aceitou recebe 409 aceite_pendente sem tocar a
 * Evolution (o caso de quebra: um portão que libera quem nunca aceitou); quem aceitou a versão 1 conecta.
 */
@TestPropertySource(properties = {"assistente.perfil=ATENDIMENTO", "assistente.evolution-instance=atend-teste"})
class PortaoDoTermoTest extends BaseDoPortaoDoTermo {

	@Test
	void caw4_4_quem_nunca_aceitou_recebe_409_e_a_evolution_nao_e_tocada() {
		semearClienteB();
		var r = conectarComoB();
		assertThat(status(r)).as(texto(r)).isEqualTo(409);
		assertThat(corpo(r).get("detail").asString()).isEqualTo("aceite_pendente");
		assertThat(evo.pedidos()).isEmpty();
	}

	@Test
	void caw4_2_aceitou_a_anterior_e_a_vigente_nao_exige_novo_aceite_conecta() {
		semearClienteB("1");
		var r = conectarComoB();
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
		assertThat(criacoesNaEvolution()).isEqualTo(1);
	}
}
