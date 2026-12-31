package de.interaapps.pastefy.model.responses;

import de.interaapps.pastefy.exceptions.AuthenticationException;
import de.interaapps.pastefy.exceptions.NotFoundException;

public class ExceptionResponse extends ActionResponse {

    public String exception;
    /** Set only for HTTPException, whose messages are written for the person using the app. */
    public String message;
    public boolean error = true;
    public boolean exists = false;

    public ExceptionResponse(Throwable throwable) {
        boolean clientError = throwable instanceof de.interaapps.pastefy.exceptions.HTTPException
                && ((de.interaapps.pastefy.exceptions.HTTPException) throwable).status < 500;
        if (!(throwable instanceof AuthenticationException || throwable instanceof NotFoundException || clientError))
            throwable.printStackTrace();
        success = false;

        exception = throwable.getClass().getSimpleName();
        if (throwable instanceof de.interaapps.pastefy.exceptions.HTTPException)
            message = throwable.getMessage();
    }
}
