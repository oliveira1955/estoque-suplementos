package br.com.oliveira.estoque;

class BusinessException extends RuntimeException {
 final int status;
 BusinessException(int status, String message) { super(message); this.status = status; }
 static BusinessException conflict(String message) { return new BusinessException(409,message); }
 static BusinessException invalid(String message) { return new BusinessException(400,message); }
}
