package br.com.confirmia.assistente.base.config;

import org.springframework.context.annotation.Conditional;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import br.com.confirmia.assistente.base.seguranca.SemSessao;

/**
 * No PESSOAL o módulo do atendimento nem é registrado (o callback do gateway não existe): {@code /gateway/retorno} responde o 404
 * {@code {"detail": "Not Found"}} do FastAPI em qualquer método, com ou sem barra final e com ou sem token (CA13.19, D13).
 */
@RestController
@Conditional(SoNoPerfil.Pessoal.class)
class SemCallbackNoPessoal {

	@RequestMapping({"/gateway/retorno", "/gateway/retorno/"})
	@SemSessao
	ResponseEntity<String> naoExiste() {
		return ResponseEntity.status(404).contentType(MediaType.APPLICATION_JSON).body("{\"detail\":\"Not Found\"}");
	}
}
